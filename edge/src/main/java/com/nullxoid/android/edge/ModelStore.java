package com.nullxoid.android.edge;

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
import java.util.Arrays;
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
        public final String title;
        public final String filename;
        public final long bytes;
        public final String sha256;

        Model(String title, String filename, long bytes, String sha256) {
            if (bytes <= 0 || !sha256.matches("[0-9a-f]{64}")) {
                throw new IllegalArgumentException("Invalid catalog identity");
            }
            this.title = title;
            this.filename = filename;
            this.bytes = bytes;
            this.sha256 = sha256;
        }
    }

    public static final List<Model> CATALOG = Collections.unmodifiableList(Arrays.asList(
            new Model("Gemma 3 270M · Q8", "gemma3-270m-it-q8.litertlm", 304005120L,
                    "757e9119fa5bd667a2774fb470ac4afcd3190a21c677f8e69a5d6bc908abdd63"),
            new Model("Gemma 3 1B · INT4", "gemma3-1b-it-int4.litertlm", 584417280L,
                    "1325ae366d31950f137c9c357b9fa89448b176d76998180c08ceaca78bba98be")));

    private static final long FREE_SPACE_RESERVE = 64L * 1024 * 1024;
    private final Path directory;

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
