package com.nullxoid.android.edge;

import com.nullxoid.android.models.shared.ModelCatalog;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BooleanSupplier;
import java.util.function.LongConsumer;

/** Only files matching a bundled identity can become native model input. */
public final class ModelStore {
    public static final class InvalidImport extends IOException {
        InvalidImport(String message) { super(message); }
    }

    public static final class Model {
        public final String id;
        public final String title;
        public final String filename;
        public final long bytes;
        public final String sha256;

        Model(String title, String filename, long bytes, String sha256) {
            this("", title, filename, bytes, sha256);
        }

        private Model(String id, String title, String filename, long bytes, String sha256) {
            if (bytes <= 0 || !sha256.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("Invalid catalog identity");
            }
            this.id = id;
            this.title = title;
            this.filename = filename;
            this.bytes = bytes;
            this.sha256 = sha256;
        }
    }

    public static final List<Model> CATALOG;
    static {
        List<Model> models = new ArrayList<>();
        for (ModelCatalog.Artifact artifact : ModelCatalog.MODELS) {
            models.add(new Model(artifact.id, artifact.title, artifact.filename, artifact.bytes, artifact.sha256));
        }
        CATALOG = Collections.unmodifiableList(models);
    }

    private static final long FREE_SPACE_RESERVE = 64L * 1024 * 1024;
    private final Path directory;
    private volatile boolean failedNativeOpen;

    public ModelStore(File directory) {
        this.directory = directory.toPath();
    }

    public File file(Model model) {
        return directory.resolve(model.sha256 + ".litertlm").toFile();
    }

    public boolean installed(Model model) {
        File file = file(model);
        return file.isFile() && file.length() == model.bytes;
    }

    public static boolean canDelete(InferenceSession.View state) {
        return state.selected == null && (state.phase == InferenceSession.Phase.EMPTY
                || state.phase == InferenceSession.Phase.FAILED);
    }

    // A native initializer that threw never returned a closeable engine to the session.
    void retainAfterFailedNativeOpen() { failedNativeOpen = true; }

    /** Install and cleanup use this store's monitor. Native selection uses the session monitor.
     * EMPTY and FAILED acknowledge that both the native turn and engine have been released. */
    public synchronized void delete(Model model, InferenceSession session) throws IOException {
        synchronized (session) {
            if (failedNativeOpen) {
                throw new InvalidImport("Restart Edge before deleting models after a failed native load.");
            }
            if (!canDelete(session.view())) {
                throw new IOException("Wait for the model to unload before deleting it.");
            }
            Files.deleteIfExists(file(model).toPath());
        }
    }

    public synchronized void discardInterruptedCopies() throws IOException {
        Files.createDirectories(directory);
        try (DirectoryStream<Path> partials = Files.newDirectoryStream(directory, "import-*.part")) {
            for (Path partial : partials) Files.deleteIfExists(partial);
        }
    }

    /** The picker stream is read once. Its name, MIME type, declared size and path are unused. */
    public synchronized File install(Model model, InputStream input, BooleanSupplier cancelled,
                                     LongConsumer progress) throws IOException {
        Files.createDirectories(directory);
        if (directory.toFile().getUsableSpace() < model.bytes + FREE_SPACE_RESERVE) {
            throw new InvalidImport("Free more storage before importing this model.");
        }
        Path staged = Files.createTempFile(directory, "import-", ".part");
        try {
            try (FileOutputStream out = new FileOutputStream(staged.toFile())) {
                copyExact(model, input, out, cancelled, progress);
                out.getFD().sync();
            }
            verifyFile(model, staged, cancelled);
            if (cancelled.getAsBoolean()) throw new InterruptedIOException();
            File target = file(model);
            if (target.exists()) {
                // Committed models are immutable, including while LiteRT has them mapped.
                verifyInstalled(model);
            } else {
                Files.move(staged, target.toPath(), StandardCopyOption.ATOMIC_MOVE);
            }
            return target;
        } finally {
            Files.deleteIfExists(staged);
        }
    }

    public void verifyInstalled(Model model) throws IOException {
        verifyFile(model, file(model).toPath(), () -> false);
    }

    private static void verifyFile(Model model, Path path, BooleanSupplier cancelled) throws IOException {
        MessageDigest digest;
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException impossible) {
            throw new AssertionError(impossible);
        }
        try (InputStream input = new DigestInputStream(Files.newInputStream(path), digest)) {
            copyExact(model, input, null, cancelled, ignored -> {});
        }
        StringBuilder hex = new StringBuilder(64);
        for (byte b : digest.digest()) {
            hex.append(Character.forDigit((b & 255) >>> 4, 16));
            hex.append(Character.forDigit(b & 15, 16));
        }
        if (!model.sha256.contentEquals(hex)) {
            throw new InvalidImport("This file does not match the selected model’s SHA-256.");
        }
    }

    private static void copyExact(Model model, InputStream input, OutputStream out,
                                  BooleanSupplier cancelled, LongConsumer progress) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        long copied = 0;
        while (true) {
            if (cancelled.getAsBoolean()) throw new InterruptedIOException();
            int limit = (int) Math.min(buffer.length, model.bytes - copied + 1);
            int count = input.read(buffer, 0, limit);
            if (count == -1) break;
            if (count == 0 || count > limit || copied + count > model.bytes) {
                throw new InvalidImport("This file does not match the selected model’s size.");
            }
            if (out != null) out.write(buffer, 0, count);
            copied += count;
            progress.accept(copied);
        }
        if (copied != model.bytes) throw new InvalidImport("This model file is incomplete.");
    }
}
