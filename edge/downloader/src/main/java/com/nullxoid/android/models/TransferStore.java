package com.nullxoid.android.models;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Public catalog model cache. The activity serializes mutations of this private directory. */
final class TransferStore {
    static final long FREE_RESERVE = 32L * 1024 * 1024;
    private static final Pattern RANGE = Pattern.compile("bytes ([0-9]{1,18})-([0-9]{1,18})/([0-9]{1,18})");
    private static final Pattern STRONG_ETAG = Pattern.compile("\"[!#-~]{1,200}\"");

    static final class Spec {
        final long bytes;
        final String sha256;
        Spec(long bytes, String sha256) {
            if (bytes <= 0 || bytes > (8L << 30) || !sha256.matches("[a-f0-9]{64}")) {
                throw new IllegalArgumentException("Invalid model dimensions");
            }
            this.bytes = bytes;
            this.sha256 = sha256;
        }
    }
    interface Source { Response open(long offset, String validator) throws IOException; }
    interface Response extends Closeable {
        int status();
        String header(String name);
        InputStream body() throws IOException;
    }
    interface Progress { void update(long bytes, boolean verifying); }
    interface Space { long available(File dir); }

    /** All messages from this exception are constant, suitable for the UI. */
    static final class Problem extends IOException { Problem(String message) { super(message); } }
    static final class Paused extends InterruptedIOException { Paused() { super("Paused"); } }

    private final File dir;
    private final Space space;
    TransferStore(File dir) { this(dir, File::getUsableSpace); }
    TransferStore(File dir, Space space) { this.dir = dir; this.space = space; }
    File completed(Spec spec) { return new File(dir, spec.sha256 + ".litertlm"); }
    private File part(Spec spec) { return new File(dir, spec.sha256 + ".part"); }
    private File tag(Spec spec) { return new File(dir, spec.sha256 + ".etag"); }
    private File tagTemp(Spec spec) { return new File(dir, spec.sha256 + ".etag.tmp"); }
    long partialBytes(Spec spec) { return part(spec).length(); }
    void discard(Spec spec) throws IOException {
        Files.deleteIfExists(part(spec).toPath());
        Files.deleteIfExists(tag(spec).toPath());
        Files.deleteIfExists(tagTemp(spec).toPath());
    }
    void delete(Spec spec) throws IOException {
        discard(spec);
        Files.deleteIfExists(completed(spec).toPath());
    }
    private static void check(AtomicBoolean pause) throws Paused {
        if (pause.get() || Thread.currentThread().isInterrupted()) throw new Paused();
    }
    private static void move(File from, File to) throws IOException {
        Files.move(from.toPath(), to.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
    }
    private String resumeTag(Spec spec) throws IOException {
        File file = tag(spec);
        if (!file.isFile() || file.length() > 202) return null;
        String text = new String(Files.readAllBytes(file.toPath()), StandardCharsets.US_ASCII);
        return strong(text) ? text : null;
    }
    private static boolean strong(String text) { return text != null && STRONG_ETAG.matcher(text).matches(); }
    private void saveTag(Spec spec, String value) throws IOException {
        try (FileOutputStream out = new FileOutputStream(tagTemp(spec))) {
            out.write(value.getBytes(StandardCharsets.US_ASCII));
            out.getFD().sync();
        }
        move(tagTemp(spec), tag(spec));
    }
    private void checkSpace(Spec spec, long offset) throws Problem {
        // Edge independently installs a second copy. Leave room for it and filesystem overhead.
        if (space.available(dir) < spec.bytes - offset + spec.bytes + FREE_RESERVE) {
            throw new Problem("Free up space for the download and Edge’s separate model copy.");
        }
    }
    private static String hex(byte[] bytes) {
        StringBuilder s = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            s.append(Character.forDigit((b >>> 4) & 15, 16));
            s.append(Character.forDigit(b & 15, 16));
        }
        return s.toString();
    }
    private static boolean verified(File file, Spec spec, AtomicBoolean pause, Progress progress) throws IOException {
        if (!file.isFile() || file.length() != spec.bytes) return false;
        MessageDigest digest;
        try { digest = MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
        byte[] buffer = new byte[64 * 1024];
        long read = 0;
        progress.update(read, true);
        try (InputStream in = new FileInputStream(file)) {
            int n;
            while ((n = in.read(buffer)) != -1) {
                check(pause);
                read += n;
                if (read > spec.bytes) return false;
                digest.update(buffer, 0, n);
                progress.update(read, true);
            }
        }
        check(pause);
        return read == spec.bytes && spec.sha256.equals(hex(digest.digest()));
    }
    boolean verifyCache(Spec spec, AtomicBoolean pause, Progress progress) throws IOException {
        return verified(completed(spec), spec, pause, progress);
    }
    private void finish(Spec spec, AtomicBoolean pause, Progress progress) throws IOException {
        if (!verified(part(spec), spec, pause, progress)) {
            discard(spec);
            throw new Problem("The downloaded model failed its SHA-256 check. Its partial copy was removed.");
        }
        check(pause);
        move(part(spec), completed(spec));
        Files.deleteIfExists(tag(spec).toPath());
    }
    private static long rangeEnd(String value, long offset, long total) {
        if (value == null) return -1;
        Matcher m = RANGE.matcher(value);
        if (!m.matches()) return -1;
        long start = Long.parseLong(m.group(1)), end = Long.parseLong(m.group(2));
        return start == offset && end >= start && end < total && Long.parseLong(m.group(3)) == total ? end : -1;
    }
    private static boolean lengthMatches(String value, long expected) {
        if (value == null) return true;
        try { return value.matches("[0-9]{1,18}") && Long.parseLong(value) == expected; }
        catch (NumberFormatException invalid) { return false; }
    }
    private static boolean copyExact(InputStream in, File target, long offset, long count,
                                     AtomicBoolean pause, Progress progress) throws IOException {
        byte[] buffer = new byte[64 * 1024];
        try (FileOutputStream out = new FileOutputStream(target, offset > 0)) {
            long remaining = count;
            while (remaining > 0) {
                check(pause);
                int n = in.read(buffer, 0, (int) Math.min(buffer.length, remaining));
                if (n == -1) throw new EOFException("Download interrupted");
                if (n == 0) throw new IOException("Empty read");
                out.write(buffer, 0, n);
                remaining -= n;
                progress.update(offset + count - remaining, false);
            }
            check(pause);
            if (in.read() != -1) return false;
            out.getFD().sync();
            return true;
        }
    }
    private File selectionStage() { return new File(dir, "browser-selection.tmp"); }
    void clearSelectionStage() throws IOException { Files.deleteIfExists(selectionStage().toPath()); }

    /** The caller owns the picker stream. A failed selection leaves cached and resumable copies intact. */
    void importSelection(Spec spec, InputStream input, AtomicBoolean pause, Progress progress) throws IOException {
        Files.createDirectories(dir.toPath());
        clearSelectionStage();
        check(pause);
        checkSpace(spec, 0);
        File stage = selectionStage();
        try {
            if (!copyExact(input, stage, 0, spec.bytes, pause, progress) || !verified(stage, spec, pause, progress)) {
                throw new Problem("This file does not match the selected model. Choose the listed .litertlm file from Downloads.");
            }
            check(pause);
            move(stage, completed(spec));
            try { discard(spec); } catch (IOException ignored) { /* A verified copy takes precedence over a leftover partial. */ }
        } catch (EOFException shortFile) {
            throw new Problem("This file is incomplete. Wait for the browser download to finish and choose it again.");
        } finally {
            clearSelectionStage();
        }
    }
    File obtain(Spec spec, Source source, AtomicBoolean pause, Progress progress) throws IOException {
        Files.createDirectories(dir.toPath());
        check(pause);
        if (verifyCache(spec, pause, progress)) return completed(spec);
        Files.deleteIfExists(completed(spec).toPath());
        long offset = partialBytes(spec);
        if (offset == spec.bytes) {
            finish(spec, pause, progress);
            return completed(spec);
        }
        String validator = resumeTag(spec);
        if (offset == 0 || offset > spec.bytes || validator == null) {
            discard(spec);
            offset = 0;
            validator = null;
        }
        boolean resetOnce = false;
        for (int request = 0; request < 32; request++) {
            check(pause);
            checkSpace(spec, offset);
            progress.update(offset, false);
            try (Response response = source.open(offset, validator)) {
                int status = response.status();
                if (status == 401 || status == 403) {
                    throw new Problem("Publisher access was denied. Use Download in browser with the account that has access to this model.");
                }
                if (status != 200 && status != 206 && status != 416) {
                    throw new Problem("The publisher did not return the model. Resume to retry.");
                }
                String encoding = response.header("Content-Encoding");
                if (encoding != null && !encoding.equalsIgnoreCase("identity")) {
                    throw new Problem("The model server returned an unsupported encoding.");
                }
                String etag = response.header("ETag");
                long end = spec.bytes - 1;
                if (status == 206) end = rangeEnd(response.header("Content-Range"), offset, spec.bytes);
                if (status == 416 || (status == 206 && (offset == 0 || end < 0 || !etagEquals(validator, etag)))) {
                    if (offset > 0 && !resetOnce) {
                        discard(spec);
                        validator = null;
                        offset = 0;
                        resetOnce = true;
                        continue;
                    }
                    throw new Problem("The server returned an invalid model range.");
                }
                if (status == 200) {
                    if (response.header("Content-Range") != null) throw new Problem("Unexpected range in a full response.");
                    // A server may reject If-Range with a full 200. Never append that response.
                    // Discarding an old partial reclaims its bytes before writing the full response.
                    checkSpace(spec, offset);
                    discard(spec);
                    offset = 0;
                    validator = strong(etag) ? etag : null;
                }
                long count = end - offset + 1;
                if (!lengthMatches(response.header("Content-Length"), count)) {
                    throw new Problem("The server’s reported size disagrees with the catalog range.");
                }
                if (status == 200 && validator != null) saveTag(spec, validator);
                try (InputStream in = response.body()) {
                    if (!copyExact(in, part(spec), offset, count, pause, progress)) {
                        discard(spec);
                        throw new Problem("The server returned more bytes than the catalog permits.");
                    }
                } catch (IOException interrupted) {
                    if (validator == null) discard(spec);
                    throw interrupted;
                }
                offset = end + 1;
            }
            if (offset == spec.bytes) {
                finish(spec, pause, progress);
                return completed(spec);
            }
        }
        throw new Problem("The server returned too many small ranges. Resume to retry.");
    }
    private static boolean etagEquals(String expected, String actual) {
        return strong(expected) && expected.equals(actual);
    }
}
