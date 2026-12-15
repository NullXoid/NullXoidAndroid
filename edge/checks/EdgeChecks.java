package com.nullxoid.android.edge;

import static com.nullxoid.android.edge.InferenceSession.Phase.*;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

/** Exercises production code with synthetic bytes and a controllable native boundary. */
public final class EdgeChecks {
    public static void main(String[] args) throws Exception {
        checkImports();
        checkLifecycle();
        checkStalledStop();
        checkModelRemoval();
    }

    private static void checkImports() throws Exception {
        Path dir = Files.createTempDirectory("edge-check-");
        try {
            var store = new ModelStore(dir.toFile());
            byte[] good = "synthetic model".getBytes(StandardCharsets.UTF_8);
            String sha = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(good));
            var model = new ModelStore.Model("Sample", "../../untrusted", good.length, sha);
            Files.write(dir.resolve("import-abandoned.part"), good);
            store.discardInterruptedCopies();
            require(!Files.exists(dir.resolve("import-abandoned.part")), "startup cleanup");

            reject(() -> store.install(model, stream(Arrays.copyOf(good, 3)), () -> false, n -> {}));
            var oversized = stream(new byte[1000]);
            reject(() -> store.install(model, oversized, () -> false, n -> {}));
            require(oversized.available() == 1000 - good.length - 1, "bounded provider read");
            reject(() -> store.install(model, stream(new byte[good.length]), () -> false, n -> {}));
            reject(() -> store.install(model, stream(good), () -> true, n -> {}));
            // Change the test staging bytes after the stream was copied, before promotion.
            reject(() -> store.install(model, stream(good), () -> false, n -> {
                try (var parts = Files.newDirectoryStream(dir, "import-*.part")) {
                    Files.write(parts.iterator().next(), new byte[good.length]);
                } catch (IOException failure) {
                    throw new AssertionError(failure);
                }
            }));
            require(!store.installed(model), "partial model activated");

            File installed = store.install(model, stream(good), () -> false, n -> {});
            require(installed.toPath().equals(dir.resolve(sha + ".litertlm")), "confined model");
            store.verifyInstalled(model);
            store.install(model, stream(good), () -> false, n -> {});
            reject(() -> store.install(model, new InputStream() {
                @Override public int read() throws IOException { throw new IOException("closed"); }
            }, () -> false, n -> {}));
            require(Arrays.equals(Files.readAllBytes(installed.toPath()), good), "prior installation lost");
            try (var files = Files.list(dir)) { require(files.count() == 1, "leaked staging file"); }
            Files.write(installed.toPath(), new byte[good.length]);
            reject(() -> store.verifyInstalled(model));
            System.out.println("PASS import: bound, truncation, digest, cancellation, provider loss, "
                    + "staged-byte verification, atomic installation, orphan cleanup and pre-load verification");
        } finally {
            try (var paths = Files.walk(dir)) {
                for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) Files.delete(path);
            }
        }
    }

    private static ByteArrayInputStream stream(byte[] data) { return new ByteArrayInputStream(data); }
    private interface IoAction { void run() throws IOException; }
    private static void reject(IoAction action) throws IOException {
        try { action.run(); }
        catch (IOException expected) { return; }
        throw new AssertionError("invalid input accepted");
    }
    private static void require(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static final class Call implements InferenceSession.Turn {
        final Harness h;
        final CountDownLatch cancelled = new CountDownLatch(1);
        volatile InferenceSession.Output output;
        boolean closed;
        Call(Harness h) { this.h = h; }
        public void start(String prompt, InferenceSession.Output output) {
            this.output = output;
            h.calls.add(this);
        }
        public void cancel() { cancelled.countDown(); }
        public void close() {
            require(!closed, "double conversation close");
            closed = true;
            h.events.add("close turn");
        }
    }

    private static final class Harness implements AutoCloseable {
        final ExecutorService worker = Executors.newSingleThreadExecutor();
        final ScheduledExecutorService clock = Executors.newSingleThreadScheduledExecutor();
        final BlockingQueue<Call> calls = new LinkedBlockingQueue<>();
        final List<String> events = new CopyOnWriteArrayList<>();
        final AtomicInteger engines = new AtomicInteger();
        final InferenceSession session;

        Harness(long timeout) {
            session = new InferenceSession(file -> {
                if (file.getName().equals("unloadable")) throw new IOException();
                require(engines.incrementAndGet() == 1, "multiple heavy engines");
                events.add("open " + file);
                return new InferenceSession.Engine() {
                    Call current;
                    public Call newTurn() {
                        require(current == null || current.closed, "previous conversation still open");
                        current = new Call(Harness.this);
                        return current;
                    }
                    public void close() {
                        require(current == null || current.closed, "closed active engine");
                        events.add("close " + file);
                        engines.decrementAndGet();
                    }
                };
            }, worker, clock, timeout, state -> {});
        }
        void drain() throws Exception { worker.submit(() -> {}).get(3, TimeUnit.SECONDS); }
        void phase(InferenceSession.Phase wanted) throws Exception {
            drain();
            require(session.view().phase == wanted, "expected " + wanted + ", got " + session.view().phase);
        }
        Call run() throws Exception {
            session.run(InferenceSession.Sample.COLORS);
            Call call = calls.poll(3, TimeUnit.SECONDS);
            require(call != null, "native dispatch missing");
            return call;
        }
        public void close() { worker.shutdownNow(); clock.shutdownNow(); }
    }

    private static void checkLifecycle() throws Exception {
        try (var h = new Harness(5000)) {
            h.session.select(new File("unloadable"));
            h.phase(FAILED);
            h.session.select(new File("first"));
            h.phase(READY);
            var first = h.run();
            first.output.text("cyan");
            require(h.session.view().text.equals("cyan"), "missing streamed text");
            h.session.stop();
            require(first.cancelled.await(3, TimeUnit.SECONDS), "native cancel missing");
            first.output.text("late");
            h.phase(STOPPING);
            require(!first.closed && h.session.view().text.equals("cyan"), "premature release or stale text");
            first.output.ended(true);
            h.phase(READY);
            require(h.session.view().stopped, "acknowledged Stop was lost");
            var second = h.run();
            require(!h.session.view().stopped, "a new turn inherited Stop");
            first.output.ended(false);
            first.output.text("stale");
            second.output.text("green");
            h.phase(GENERATING);
            require(h.session.view().text.equals("green"), "old callback reached new turn");

            h.session.select(new File("second"));
            require(second.cancelled.await(3, TimeUnit.SECONDS), "switch missed cancel");
            h.phase(STOPPING);
            second.output.ended(false);
            h.phase(READY);
            require(!h.session.view().stopped, "model switch reported as a manual Stop");
            require(h.events.indexOf("close first") < h.events.indexOf("open second"), "switch order");
            var third = h.run();
            third.output.text("synthetic");
            h.session.select(null);
            require(h.session.view().text.isEmpty(), "background did not hide output immediately");
            third.output.text("late after background");
            third.output.ended(true);
            h.phase(EMPTY);
            require(h.engines.get() == 0 && h.session.view().text.isEmpty(), "unload failed");
            h.session.select(new File("first"));
            h.phase(READY);
            var completed = h.run();
            completed.output.text("blue");
            completed.output.ended(false);
            h.phase(READY);
            require(h.session.view().text.equals("blue"), "completion lost output");
            var failed = h.run();
            failed.output.ended(true);
            h.phase(FAILED);
            require(h.engines.get() == 0, "runtime error leaked engine");
            System.out.println("PASS lifecycle: load failure, stream, native Stop acknowledgement, "
                    + "fresh turn, switch, stale callbacks, foreground exit, completion and error");
        }
    }

    private static void checkStalledStop() throws Exception {
        try (var h = new Harness(60)) {
            h.session.select(new File("first"));
            h.phase(READY);
            var stalled = h.run();
            h.session.stop();
            h.clock.schedule(() -> {}, 100, TimeUnit.MILLISECONDS).get(3, TimeUnit.SECONDS);
            h.phase(STALLED);
            require(!ModelStore.canDelete(h.session.view()), "stalled model deletable");
            h.session.select(new File("second"));
            stalled.output.ended(false);
            h.phase(STALLED);
            require(!stalled.closed && !h.events.contains("open second"), "unsafe stalled-engine reuse");
            System.out.println("PASS stalled native callback: process quarantined until explicit restart");
        }
    }

    private static void checkModelRemoval() throws Exception {
        Path dir = Files.createTempDirectory("edge-remove-");
        byte[] bytes = "local synthetic weights".getBytes(StandardCharsets.UTF_8);
        String digest = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        var model = new ModelStore.Model("fixture", "fixture.litertlm", bytes.length, digest);
        var store = new ModelStore(dir.toFile());
        File installed = store.install(model, stream(bytes), () -> false, n -> {});
        try (var h = new Harness(5000)) {
            CountDownLatch load = new CountDownLatch(1);
            h.worker.submit(() -> load.await(3, TimeUnit.SECONDS));
            h.session.select(installed);
            require(h.session.view().phase == LOADING, "expected pending native load");
            reject(() -> store.delete(model, h.session));
            load.countDown();
            h.phase(READY);
            reject(() -> store.delete(model, h.session));
            Call running = h.run();
            reject(() -> store.delete(model, h.session));
            h.session.select(null);
            h.phase(STOPPING);
            require(h.session.view().selected == null, "desired selection cleared");
            reject(() -> store.delete(model, h.session));
            require(installed.exists() && !running.closed, "native model removed during cancellation");
            running.output.ended(false);
            h.phase(EMPTY);

            h.session.select(installed);
            h.phase(READY);
            CountDownLatch unload = new CountDownLatch(1);
            h.worker.submit(() -> unload.await(3, TimeUnit.SECONDS));
            h.session.select(null);
            require(h.session.view().phase == UNLOADING, "expected pending native release");
            reject(() -> store.delete(model, h.session));
            unload.countDown();
            h.phase(EMPTY);
            require(h.engines.get() == 0, "engine still mapped");
            store.delete(model, h.session);
            require(!installed.exists(), "released model survived deletion");
            // Manual import after deletion uses the same verifier as the IPC handoff.
            store.install(model, stream(bytes), () -> false, n -> {});
            store.verifyInstalled(model);
            store.retainAfterFailedNativeOpen();
            reject(() -> store.delete(model, h.session));
            require(installed.exists(), "unconfirmed native ownership allowed deletion");
            System.out.println("PASS model management: reject deletion while loading, ready, generating, "
                    + "stopping, unloading or after uncertain native open; delete after release; verified re-import");
        } finally {
            Files.deleteIfExists(installed.toPath());
            Files.deleteIfExists(dir);
        }
    }
}
