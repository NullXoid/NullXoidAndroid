package com.nullxoid.android.edge;

import java.io.File;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.Executor;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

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
        void close() throws Exception;
    }
    public interface Turn {
        void start(String prompt, Output output) throws Exception;
        void cancel() throws Exception;
        void close() throws Exception;
    }
    public interface Output {
        void text(String delta);
        void ended(boolean failed);
    }
    public static final class View {
        public final Phase phase;
        public final File selected;
        public final String text;
        public final String error;

        private View(Phase phase, File selected, String text, String error) {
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

    public InferenceSession(Backend backend, Executor serialWorker, ScheduledExecutorService clock,
                            long stopTimeoutMs, Consumer<View> observer) {
        this.backend = backend;
        this.worker = serialWorker;
        this.clock = clock;
        this.stopTimeoutMs = stopTimeoutMs;
        this.observer = observer;
    }

    public synchronized View view() { return new View(phase, desired, text, error); }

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
        error = "";
        if (active != 0) {
            stop();
        } else {
            publish(model == null ? Phase.UNLOADING : Phase.LOADING);
            worker.execute(this::reconcile);
        }
    }

    public synchronized void run(Sample sample) {
        if (phase != Phase.READY) return;
        long id = ++sequence;
        active = id;
        text = "";
        error = "";
        publish(Phase.GENERATING);
        worker.execute(() -> start(id, sample));
    }

    public synchronized void stop() {
        if (active == 0 || phase == Phase.STALLED) return;
        if (phase == Phase.STOPPING) {
            publish(Phase.STOPPING);
            return;
        }
        long id = active;
        publish(Phase.STOPPING);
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
        error = "Native inference did not shut down safely. Close and reopen the prototype.";
        text = "";
        publish(Phase.STALLED);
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

    private void start(long id, Sample sample) {
        try {
            if (isGenerating(id)) turn = bounded(engine::newTurn);
            if (!isGenerating(id)) {
                finish(id, false);
                return;
            }
            turn.start(sample.prompt, new Output() {
                @Override public void text(String delta) { append(id, delta); }
                @Override public void ended(boolean failed) { worker.execute(() -> finish(id, failed)); }
            });
        } catch (Exception | LinkageError | OutOfMemoryError failure) {
            // A failed native dispatch leaves ownership uncertain until process exit.
            stall();
        }
    }

    private synchronized boolean isGenerating(long id) {
        return active == id && phase == Phase.GENERATING;
    }

    private synchronized void append(long id, String delta) {
        if (!isGenerating(id) || delta.isEmpty()) return;
        int count = Math.min(delta.length(), 4096 - text.length());
        if (count > 0) {
            text += delta.substring(0, count);
            publish(Phase.GENERATING);
        }
    }

    /** Runs after native onDone/onError, on a different thread from the JNI callback. */
    private void finish(long id, boolean failed) {
        if (!isActive(id)) return;
        if (turn != null) {
            try {
                bounded(() -> { turn.close(); return null; });
                turn = null;
            } catch (Exception | LinkageError | OutOfMemoryError failure) {
                stall();
                return;
            }
        }
        synchronized (this) {
            if (!isActive(id)) return;
            if (stopTimer != null) stopTimer.cancel(false);
            stopTimer = null;
            if (failed && phase != Phase.STOPPING) {
                desired = null;
                error = "Generation failed. Reload the model to try again.";
            }
            active = 0;
        }
        reconcile();
    }
}
