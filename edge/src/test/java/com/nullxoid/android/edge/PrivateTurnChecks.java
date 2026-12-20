package com.nullxoid.android.edge;

import java.io.File;
import java.util.List;
import java.util.ArrayList;
import java.util.ArrayDeque;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

/** Uses a controlled serial worker and native callbacks. Also runnable without an Android SDK. */
final class PrivateTurnChecks {
    private static void check(boolean condition, String description) {
        if (!condition) throw new AssertionError(description);
    }

    static void promptBudget() {
        check(PrivatePrompt.inputAllowance(2048,1024,512)==500, "runtime reported capacity wins");
        check(PrivatePrompt.inputAllowance(1024,0,256)==756, "fallback capacity");
        check(PrivatePrompt.dropCount(8,2048,1024)==4 && PrivatePrompt.dropCount(5,0,512)==3 &&
                PrivatePrompt.dropCount(0,4096,512)==0,"remove whole older turns");
        PrivatePrompt single = PrivatePrompt.build(List.of("user"), List.of("test"), 1);
        check(single.question.equals("test") && single.history.isEmpty(), "current message");
        String newest = "日".repeat(400);
        PrivatePrompt p = PrivatePrompt.build(List.of("user","assistant","user"),
                List.of("first topic","assistant answer",newest), 5);
        check(p.question.equals(newest) && p.history.get(0).model().equals("assistant answer") && p.omittedHistory,"role-aware complete turns");
        PrivatePrompt incomplete = PrivatePrompt.build(List.of("user","user"), List.of("stopped","Assistant: literal text"),2);
        check(incomplete.question.equals("Assistant: literal text") && incomplete.history.isEmpty() && incomplete.omittedHistory,"cancelled turn or role injection");
        boolean refused = false;
        try { PrivatePrompt.build(List.of("user"), List.of("日".repeat(6000)), 1); }
        catch (IllegalArgumentException expected) { refused = true; }
        check(refused, "oversize input must be rejected whole");
    }

    static final class Sink implements InferenceSession.PrivateOutput {
        final List<String> privateUpdates = new ArrayList<>();
        final List<Boolean> completions = new ArrayList<>();
        final List<Boolean> emptyAttempts = new ArrayList<>();
        final List<String> notices = new ArrayList<>();
        boolean limited, clipped;
        public void contextLimit() { limited = true; }
        public void clipped() { clipped = true; }
        public void notice(String message) { notices.add(message); }
        public void emptyReply(boolean retrying) { emptyAttempts.add(retrying); }
        public void changed(String response) { privateUpdates.add(response); }
        public void finished(boolean completed) { completions.add(completed); }
    }

    private static final class Native implements InferenceSession.Engine, InferenceSession.Turn {
        InferenceSession.Output output;
        final List<String> prompts = new ArrayList<>();
        int cancels;
        int channelEvents;
        String stopReason = "";
        public int channelEvents() { return channelEvents; }
        public String completionNotice() { return stopReason; }
        boolean tooLarge, preflightError;
        public InferenceSession.Turn newTurn() throws InferenceSession.ContextLimit {
            if (preflightError) throw new InferenceSession.ContextLimit("Model preparation failed");
            if (tooLarge) throw new InferenceSession.ContextLimit("Input limit", true);
            return this;
        }
        public void start(String prompt, InferenceSession.Output output) {
            prompts.add(prompt);
            this.output = output;
        }
        public void close() {}
        public void cancel() { cancels++; }
    }

    private static final class Runtime implements AutoCloseable {
        final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor();
        final ArrayDeque<Runnable> queue = new ArrayDeque<>();
        final Native nativeApi = new Native();
        final List<String> publicUpdates = new ArrayList<>();
        final InferenceSession session = new InferenceSession(f -> nativeApi, queue::addLast, clock, 5000,
                v -> publicUpdates.add(v.text));
        Runtime() { session.select(new File("synthetic")); drain(); }
        void drain() { while (!queue.isEmpty()) queue.removeFirst().run(); }
        public void close() { clock.shutdownNow(); }
    }

    static void organizerSignals() {
        try (Runtime r = new Runtime()) {
            var prompt = new PrivatePrompt("Classify only", List.of(), "[\"1. Test\"]", false, false, PrivatePrompt.Mode.ORGANIZE);
            Sink failed = new Sink();
            r.nativeApi.preflightError = true;
            check(r.session.runPrivate(prompt, failed), "preparation error start");
            r.drain();
            check(!failed.limited && failed.completions.equals(List.of(false)), "preparation failure treated as overflow");
            r.nativeApi.preflightError = false;
            Sink overflow = new Sink();
            r.nativeApi.tooLarge = true;
            check(r.session.runPrivate(prompt, overflow), "organizer preflight");
            r.drain();
            check(overflow.limited && overflow.completions.equals(List.of(false)) && overflow.emptyAttempts.isEmpty(),
                "context rejection must split without retrying as an empty generation");
            r.nativeApi.tooLarge = false;
            Sink retry = new Sink();
            check(r.session.runPrivate(prompt, retry), "organizer start");
            r.drain();
            r.nativeApi.output.ended(false);
            r.drain();
            check(r.nativeApi.prompts.equals(List.of(prompt.question,prompt.question)), "changed excerpts on retry");
            r.nativeApi.stopReason = "Limit";
            r.nativeApi.output.text("1 IDEA STATED");
            r.nativeApi.output.ended(false);
            r.drain();
            check(retry.clipped && retry.completions.equals(List.of(true)), "truncated reply must be identifiable");
            Sink next = new Sink();
            check(r.session.runPrivate("different turn",next), "next turn");
            r.drain();
            r.session.stopPrivate(retry);
            r.drain();
            check(r.nativeApi.cancels == 0 && next.completions.isEmpty(), "stale cancel reached the new turn");
            r.session.stopPrivate(next);
            r.drain();
            check(r.nativeApi.cancels == 1 && next.completions.equals(List.of(false)), "active cancel missed");
        }
    }

    static void isolationAndCompletion() {
        try (Runtime r = new Runtime()) {
            Sink sink = new Sink();
            check(!r.session.runPrivate("日".repeat(6000), sink), "native boundary accepted oversize prompt");
            check(r.session.runPrivate("test question", sink), "private start");
            r.drain();
            InferenceSession.Output old = r.nativeApi.output;
            old.text("synthetic reply");
            old.text("!");
            check(r.session.view().text.isEmpty(), "private text escaped to View");
            old.ended(false);
            r.drain();
            check(sink.privateUpdates.equals(List.of("synthetic reply", "synthetic reply!")), "stream");
            check(sink.completions.equals(List.of(true)), "completed private answer");
            check(r.publicUpdates.stream().allMatch(String::isEmpty), "private text escaped to observer");
            r.session.run(InferenceSession.Sample.DAYS);
            r.drain();
            old.text("late former private response");
            old.ended(true);
            r.nativeApi.output.text("public");
            r.drain();
            check(r.session.view().text.equals("public"), "separate sample state");
            check(r.nativeApi.prompts.get(1).equals(InferenceSession.Sample.DAYS.prompt), "sample dispatch");
        }
    }

    static void stopSwitchAndFailure() {
        try (Runtime r = new Runtime()) {
            Sink queued = new Sink();
            r.session.runPrivate("pending private input", queued);
            r.session.stopPrivate();
            r.drain();
            check(r.nativeApi.prompts.isEmpty() && queued.completions.equals(List.of(false)),
                    "revoked prompt reached new native conversation");
            Sink a = new Sink();
            r.session.runPrivate("current", a);
            r.drain();
            InferenceSession.Output old = r.nativeApi.output;
            old.text("accepted");
            r.session.select(new File("second-synthetic"));
            old.text("late on switch");
            r.drain();
            check(r.nativeApi.cancels == 1, "switch missing native cancellation");
            old.ended(false);
            r.drain();
            check(a.privateUpdates.equals(List.of("accepted")) && a.completions.equals(List.of(false)), "stale native update");
            Sink b = new Sink();
            r.session.runPrivate("other chat", b);
            r.drain();
            old.text("late on new chat");
            r.nativeApi.output.text("incomplete");
            r.nativeApi.output.ended(true);
            r.drain();
            check(b.privateUpdates.equals(List.of("incomplete")) && b.completions.equals(List.of(false)), "failed turn saved");
            check(r.publicUpdates.stream().allMatch(String::isEmpty), "private text in public state");
        }
    }

    static void emptyGeneration() {
        PrivatePrompt p = PrivatePrompt.build(List.of("user"), List.of("A synthetic question"), 1);
        try (Runtime r = new Runtime()) {
            Sink sink = new Sink();
            r.session.runPrivate(p, sink);
            r.drain();
            InferenceSession.Output original = r.nativeApi.output;
            r.nativeApi.channelEvents = 253;
            r.nativeApi.stopReason = "Reply reached the generation limit.";
            original.text(" \n\u200b");
            original.ended(false);
            r.drain();
            check(r.nativeApi.prompts.equals(List.of(p.question, p.question)) && !p.retryEmpty().instruction.equals(p.instruction),
                    "retry must keep the question and change the instruction");
            original.text("stale"); original.ended(true);
            r.nativeApi.channelEvents = 0;
            r.nativeApi.stopReason = "";
            r.nativeApi.output.text("new answer"); r.nativeApi.output.ended(false);
            r.drain();
            check(sink.completions.equals(List.of(true)) && sink.emptyAttempts.equals(List.of(true)), "one completion");
            check(sink.privateUpdates.get(sink.privateUpdates.size()-1).equals("new answer"), "retry isolated");
            check(sink.notices.equals(List.of("Only non-display channel data at the token cap.",
                    "Retry produced a visible reply.")), "first cap confused with a clipped final reply");
            check(r.session.view().phase==InferenceSession.Phase.READY, "engine usable");
        }
        try (Runtime r = new Runtime()) {
            Sink sink = new Sink();
            r.session.runPrivate(p, sink); r.drain();
            for (int i=0; i<2; i++) { r.nativeApi.output.ended(false); r.drain(); }
            check(sink.completions.equals(List.of(false)) && sink.emptyAttempts.equals(List.of(true,false)), "double blank");
            check(sink.notices.equals(List.of("No text callbacks.", "No text callbacks.")), "missing attempt reasons");
            check(r.nativeApi.prompts.size()==2 && r.session.view().phase==InferenceSession.Phase.READY, "bounded retry");
        }
        try (Runtime r = new Runtime()) {
            Sink sink = new Sink();
            r.session.runPrivate(p, sink); r.drain();
            r.nativeApi.output.ended(false);
            r.queue.removeFirst().run(); // First handle closed, retry queued.
            r.session.stopPrivate(); r.drain();
            check(r.nativeApi.prompts.size()==1 && sink.completions.equals(List.of(false)), "cancel between tries");
        }
        try (Runtime r = new Runtime()) {
            Sink sink = new Sink();
            r.session.runPrivate(p, sink); r.drain();
            r.nativeApi.output.ended(true); r.drain();
            check(r.nativeApi.prompts.size()==1 && sink.emptyAttempts.isEmpty(), "native error was retried");
            check(sink.completions.equals(List.of(false)), "error saved");
        }
        try (Runtime r = new Runtime()) {
            Sink sink = new Sink();
            r.session.runPrivate(p, sink); r.drain();
            r.nativeApi.output.ended(false); r.drain();
            r.nativeApi.stopReason = "Reply reached the generation limit.";
            r.nativeApi.output.text("A visible but partial answer");
            r.nativeApi.output.ended(false); r.drain();
            check(sink.notices.contains(r.nativeApi.stopReason), "the final attempt's cap must be retained");
        }
        try (Runtime r = new Runtime()) {
            Sink sink = new Sink();
            r.session.runPrivate(p, sink); r.drain();
            r.nativeApi.output.ended(false); r.drain();
            InferenceSession.Output retry = r.nativeApi.output;
            r.session.select(new File("second"));
            retry.text("late"); retry.ended(false); r.drain();
            check(sink.completions.equals(List.of(false)) && sink.privateUpdates.isEmpty(), "switch leaked a retry");
            check(r.nativeApi.prompts.size()==2 && r.session.view().phase==InferenceSession.Phase.READY, "switch failed");
        }
    }

    public static void main(String[] args) {
        organizerSignals();
        emptyGeneration();
        promptBudget();
        isolationAndCompletion();
        stopSwitchAndFailure();
        System.out.println("PASS private chat: UTF-8 prompt budget, history, private streaming, completion, cancellation, switch, late callbacks and sample isolation");
    }
}
