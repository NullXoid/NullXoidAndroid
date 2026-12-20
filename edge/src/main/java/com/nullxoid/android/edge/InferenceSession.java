package com.nullxoid.android.edge;

import java.io.File;
import java.util.List;

import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.BooleanSupplier;

/** One engine per process. Only the serial worker opens, calls or closes native objects. */
public final class InferenceSession {
    public enum Phase { EMPTY, LOADING, READY, GENERATING, STOPPING, UNLOADING, FAILED, STALLED }
    public enum Sample {
        COLORS("Name three colors, one per line."),
        DAYS("List the seven days of the week in order.");
        public final String prompt;
        Sample(String prompt) { this.prompt = prompt; }
    }

    public interface Backend { Engine open(File model) throws Exception; }
    public interface Engine {
        Turn newTurn() throws Exception;
        default Turn newTurn(PrivatePrompt prompt, Consumer<String> status, BooleanSupplier cancelled) throws Exception { return newTurn(); }
        void close() throws Exception;
    }
    public interface Turn {
        void start(String prompt, Output output) throws Exception;
        default String completionNotice() { return ""; }
        default int channelEvents() { return 0; }
        void cancel() throws Exception;
        void close() throws Exception;
    }
    public interface Output {
        void text(String delta);
        void ended(boolean failed);
    }
    /** Private output never enters View, its observer or the sample transcript. */
    public interface PrivateOutput {
        void changed(String response);
        default void notice(String message) {}
        default void emptyReply(boolean retrying) {}
        default void contextLimit() {}
        default void clipped() {}
        void finished(boolean completed);
    }
    public static final class View {
        public final Phase phase;
        public final File selected;
        public final String text;
        public final String error;

        public final boolean stopped;

        private View(Phase phase, File selected, String text, String error, boolean stopped) {
            this.stopped = stopped;
            this.phase = phase;
            this.selected = selected;
            this.text = text;
            this.error = error;
        }
    }

    private final Backend backend;
    private final Executor worker;
    private final ScheduledExecutorService clock;
    private final Consumer<View> observer;
    private final long stopTimeoutMs;
    // Access the following native handles only on the worker.
    private Engine engine;
    private File loaded;
    private Turn turn;

    // UI commands, timers and native callbacks share this short-lived monitor.
    private Phase phase = Phase.EMPTY;
    private File desired;
    private long sequence;
    private long active;
    private String text = "";
    private String error = "";
    private ScheduledFuture<?> stopTimer;
    private String pendingPrompt;
    private PrivatePrompt context;
    private boolean stopped;
    private boolean outputClipped;
    private String privateText = "";
    private PrivateOutput privateOutput;

    public InferenceSession(Backend backend, Executor serialWorker, ScheduledExecutorService clock,
                            long stopTimeoutMs, Consumer<View> observer) {
        this.backend = backend;
        this.worker = serialWorker;
        this.clock = clock;
        this.stopTimeoutMs = stopTimeoutMs;
        this.observer = observer;
    }

    public synchronized View view() { return new View(phase, desired, text, error, stopped); }

    private void publish(Phase next) {
        phase = next;
        observer.accept(view());
    }

    /** Null also clears visible output immediately when the activity leaves the foreground. */
    public synchronized void select(File model) {
        text = "";
        if (phase == Phase.STALLED) {
            publish(Phase.STALLED);
            return;
        }
        desired = model;
        stopped = false;
        error = "";
        if (active != 0) {
            requestStop();
        } else {
            publish(model == null ? Phase.UNLOADING : Phase.LOADING);
            worker.execute(this::reconcile);
        }
    }

    public synchronized void run(Sample sample) {
        if (phase != Phase.READY) return;
        begin(sample.prompt, null);
    }

    public synchronized boolean runPrivate(String prompt, PrivateOutput sink) {
        if (prompt == null || prompt.isBlank() || PrivatePrompt.bytes(prompt) > PrivatePrompt.MAX_QUESTION_BYTES) return false;
        return runPrivate(new PrivatePrompt(PrivatePrompt.IDENTITY, List.of(), prompt, false, false), sink);
    }

    public synchronized boolean runPrivate(PrivatePrompt request, PrivateOutput sink) {
        if (phase != Phase.READY || request == null) return false;
        context = request;
        begin(request.question, Objects.requireNonNull(sink));
        return true;
    }

    private void begin(String prompt, PrivateOutput sink) {
        long id = ++sequence;
        active = id;
        pendingPrompt = prompt;
        privateOutput = sink;
        outputClipped = false;
        stopped = false;
        text = "";
        error = "";
        publish(Phase.GENERATING);
        worker.execute(() -> start(id));
    }

    public synchronized void stopPrivate() {
        if (privateOutput != null) stop();
    }

    synchronized void stopPrivate(PrivateOutput owner) {
        if (privateOutput == owner) stop();
    }

    private PrivateOutput detachPrivate() {
        PrivateOutput sink = privateOutput;
        privateOutput = null;
        context = null;
        privateText = "";
        pendingPrompt = null;
        return sink;
    }

    private void endPrivate(boolean completed) {
        PrivateOutput sink = detachPrivate();
        if (sink != null) sink.finished(completed);
    }

    public synchronized void stop() {
        if (phase == Phase.GENERATING) stopped = true;
        requestStop();
    }

    private void requestStop() {
        if (active == 0 || phase == Phase.STALLED) return;
        if (phase == Phase.STOPPING) {
            publish(Phase.STOPPING);
            return;
        }
        long id = active;
        publish(Phase.STOPPING);
        endPrivate(false);
        stopTimer = clock.schedule(() -> {
            synchronized (this) {
                if (active == id && phase == Phase.STOPPING) stall();
            }
        }, stopTimeoutMs, TimeUnit.MILLISECONDS);
        worker.execute(() -> {
            if (!isActive(id) || turn == null) return;
            try {
                turn.cancel();
            } catch (Exception | LinkageError | OutOfMemoryError failure) {
                stall();
            }
        });
    }

    private synchronized boolean isActive(long id) {
        return phase != Phase.STALLED && active == id;
    }

    private synchronized void stall() {
        error = "Native inference did not shut down safely. Close and reopen Edge.";
        text = "";
        publish(Phase.STALLED);
        endPrivate(false);
    }

    /** A separate timer can quarantine the engine even when a native open or close blocks. */
    private <T> T bounded(Callable<T> operation) throws Exception {
        AtomicBoolean running = new AtomicBoolean(true);
        ScheduledFuture<?> timer = clock.schedule(() -> {
            synchronized (this) { if (running.get()) stall(); }
        }, 120, TimeUnit.SECONDS);
        try {
            return operation.call();
        } finally {
            synchronized (this) { running.set(false); }
            timer.cancel(false);
        }
    }

    private void reconcile() {
        File next;
        synchronized (this) {
            if (phase == Phase.STALLED || active != 0) return;
            next = desired;
        }
        if (engine != null && !Objects.equals(next, loaded)) {
            try {
                bounded(() -> { engine.close(); return null; });
                engine = null;
                loaded = null;
            } catch (Exception | LinkageError | OutOfMemoryError failure) {
                stall();
                return;
            }
        }
        synchronized (this) {
            if (phase == Phase.STALLED) return;
            next = desired;
        }
        if (engine == null && next != null) {
            File target = next;
            try {
                engine = bounded(() -> backend.open(target));
                loaded = target;
            } catch (Exception | LinkageError | OutOfMemoryError failure) {
                synchronized (this) {
                    if (phase == Phase.STALLED) return;
                    if (target.equals(desired)) {
                        desired = null;
                        error = "Could not load this CPU model. Check the model file and available memory.";
                    }
                }
            }
        }
        synchronized (this) {
            if (phase == Phase.STALLED || active != 0) return;
            if (!Objects.equals(loaded, desired)) {
                worker.execute(this::reconcile);
            } else {
                publish(loaded != null ? Phase.READY : error.isEmpty() ? Phase.EMPTY : Phase.FAILED);
            }
        }
    }

    private void start(long id) {
        try {
            PrivatePrompt request;
            synchronized (this) { request = context; }
            if (isGenerating(id)) turn = bounded(() -> request == null ? engine.newTurn()
                : engine.newTurn(request, message -> notice(id, message), () -> !isGenerating(id)));
            String prompt;
            synchronized (this) {
                prompt = isGenerating(id) ? pendingPrompt : null;
                pendingPrompt = null;
            }
            if (prompt == null) {
                finish(id, false);
                return;
            }
            turn.start(prompt, new Output() {
                @Override public void text(String delta) { append(id, delta); }
                @Override public void ended(boolean failed) { worker.execute(() -> finish(id, failed)); }
            });
        } catch (ContextLimit limit) {
            synchronized (this) {
                if (limit.splittable && isGenerating(id) && privateOutput != null) privateOutput.contextLimit();
            }
            notice(id, limit.getMessage());
            finish(id, false);
        } catch (Exception | LinkageError | OutOfMemoryError failure) {
            // A failed native dispatch leaves ownership uncertain until process exit.
            stall();
        }
    }

    public static final class ContextLimit extends Exception {
        // A tokenizer or engine error is not evidence that a smaller request would fit.
        private final boolean splittable;
        public ContextLimit(String reason) { this(reason, false); }
        public ContextLimit(String reason, boolean measuredOverflow) {
            super(reason);
            splittable = measuredOverflow;
        }
    }

    private synchronized void notice(long id, String message) {
        if (isGenerating(id) && privateOutput != null && !message.isEmpty()) privateOutput.notice(message);
    }

    private synchronized boolean isGenerating(long id) {
        return active == id && phase == Phase.GENERATING;
    }

    private synchronized void append(long id, String delta) {
        if (!isGenerating(id) || delta.isEmpty()) return;
        if (privateOutput != null) {
            int count = Math.min(delta.length(), 16384 - privateText.length());
            if (count < delta.length()) outputClipped = true;
            if (count > 0) {
                privateText += delta.substring(0, count);
                privateOutput.changed(privateText);
            }
            return;
        }
        int count = Math.min(delta.length(), 4096 - text.length());
        if (count > 0) {
            text += delta.substring(0, count);
            publish(Phase.GENERATING);
        }
    }

    static boolean visible(String text) {
        return text.codePoints().anyMatch(c -> !Character.isWhitespace(c) && !Character.isSpaceChar(c)
            && !Character.isISOControl(c) && Character.getType(c) != Character.FORMAT);
    }

    /** Runs after native onDone/onError, on a different thread from the JNI callback. */
    private void finish(long id, boolean failed) {
        if (!isActive(id)) return;
        boolean dispatched = turn != null;
        String completion = "";
        int channels = 0;
        if (turn != null) {
            try {
                if (!failed && isGenerating(id)) {
                    try {
                        channels = turn.channelEvents();
                        completion = turn.completionNotice();
                    } catch (RuntimeException ignored) { /* Diagnostics never prevent cleanup. */ }
                }
                bounded(() -> { turn.close(); return null; });
                turn = null;
            } catch (Exception | LinkageError | OutOfMemoryError failure) {
                stall();
                return;
            }
        }
        PrivateOutput completedSink;
        boolean completed;
        synchronized (this) {
            if (!isActive(id)) return;
            if (stopTimer != null) stopTimer.cancel(false);
            stopTimer = null;
            if (failed && phase != Phase.STOPPING) {
                desired = null;
                error = "Generation failed. Reload the model to try again.";
            }
            completed = dispatched && !failed && phase == Phase.GENERATING;
            if (completed && privateOutput != null && !visible(privateText)) {
                // The JNI callback can finish normally with just a stop token. The old
                // handle is closed. Use a fresh sequence so late deltas cannot cross attempts.
                PrivatePrompt retry = context.retryEmpty();
                // A first attempt's stop reason must not mark a recovered answer as truncated.
                String reason = channels > 0 ? "Only non-display channel data" :
                    privateText.isEmpty() ? "No text callbacks" : "Only invisible characters";
                notice(id, reason + (completion.isEmpty() ? "." : " at the token cap."));
                privateOutput.emptyReply(retry != null);
                if (retry != null && isGenerating(id)) {
                    privateText = "";
                    context = retry;
                    begin(retry.question, privateOutput);
                    return;
                }
                completed = false;
            } else if (completed && privateOutput != null) {
                if (outputClipped || !completion.isEmpty()) privateOutput.clipped();
                if (!outputClipped && completion.isEmpty()) {
                    String formatted = context.displayReply(privateText);
                    if (!formatted.equals(privateText)) {
                        privateText = formatted;
                        privateOutput.changed(formatted);
                        notice(id, "Removed a one-word answer label.");
                    }
                }
                if (context.mode == PrivatePrompt.Mode.RETRY) notice(id, "Retry produced a visible reply.");
                notice(id, completion);
                if (outputClipped) notice(id, "Reply reached its display limit.");
            }
            completedSink = detachPrivate();
            active = 0;
        }
        reconcile();
        if (completedSink != null) completedSink.finished(completed);
    }
}
