package com.nullxoid.android.models;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.atomic.*;
import static org.junit.Assert.*;

public final class TransferStoreTest {
    @Rule public TemporaryFolder tmp = new TemporaryFolder();
    private static final byte[] DATA = "Synthetic public bytes for an interrupted model transfer.\n".getBytes(StandardCharsets.UTF_8);
    private static final String TAG = "\"model-v1\"";
    private static final TransferStore.Progress SILENT = (n, verifying) -> {};
    private static String digest(byte[] bytes) {
        try {
            StringBuilder hex = new StringBuilder();
            for (byte b : MessageDigest.getInstance("SHA-256").digest(bytes)) hex.append(String.format(Locale.ROOT, "%02x", b & 255));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) { throw new AssertionError(e); }
    }
    private static final TransferStore.Spec SPEC = new TransferStore.Spec(DATA.length, digest(DATA));
    private TransferStore store() { return new TransferStore(tmp.getRoot(), ignored -> Long.MAX_VALUE); }
    private static TransferStore.Response response(int status, byte[] bytes, String... headers) {
        Map<String, String> h = new HashMap<>();
        for (int i = 0; i < headers.length; i += 2) h.put(headers[i], headers[i + 1]);
        return new TransferStore.Response() {
            public int status() { return status; }
            public String header(String n) { return h.get(n); }
            public InputStream body() { return new ByteArrayInputStream(bytes); }
            public void close() {}
        };
    }
    private static TransferStore.Response full(byte[] bytes) {
        return response(200, bytes, "ETag", TAG, "Content-Length", String.valueOf(DATA.length));
    }
    private static TransferStore.Response range(int first, int last, String tag) {
        return response(206, Arrays.copyOfRange(DATA, first, last + 1), "ETag", tag, "Content-Length", String.valueOf(last - first + 1),
                "Content-Range", "bytes " + first + "-" + last + "/" + DATA.length);
    }
    private File get(TransferStore.Source source) throws IOException {
        return store().obtain(SPEC, source, new AtomicBoolean(), SILENT);
    }
    private void interruptPrefix(int n) {
        assertThrows(EOFException.class, () -> get((offset, validator) -> full(Arrays.copyOf(DATA, n))));
        assertEquals(n, store().partialBytes(SPEC));
        assertFalse(store().completed(SPEC).exists());
    }

    @Test public void browserFileReplacesResumableCopyOnlyAfterVerification() throws Exception {
        interruptPrefix(7);
        File stage = new File(tmp.getRoot(), "browser-selection.tmp");
        Files.write(stage.toPath(), new byte[] {1, 2, 3});
        store().importSelection(SPEC, new ByteArrayInputStream(DATA), new AtomicBoolean(), SILENT);
        assertArrayEquals(DATA, Files.readAllBytes(store().completed(SPEC).toPath()));
        assertEquals(0, store().partialBytes(SPEC));
        assertFalse(stage.exists());
        assertFalse(new File(tmp.getRoot(), SPEC.sha256 + ".etag").exists());
    }

    @Test public void rejectedBrowserFilesPreserveCacheAndResumablePrefix() throws Exception {
        interruptPrefix(9);
        Files.write(store().completed(SPEC).toPath(), DATA);
        byte[] changed = DATA.clone();
        changed[0] ^= 1;
        for (byte[] invalid : Arrays.asList(changed, Arrays.copyOf(DATA, 8), Arrays.copyOf(DATA, DATA.length + 1))) {
            assertThrows(TransferStore.Problem.class, () ->
                    store().importSelection(SPEC, new ByteArrayInputStream(invalid), new AtomicBoolean(), SILENT));
            assertArrayEquals(DATA, Files.readAllBytes(store().completed(SPEC).toPath()));
            assertEquals(9, store().partialBytes(SPEC));
            assertFalse(new File(tmp.getRoot(), "browser-selection.tmp").exists());
        }
    }

    @Test public void interruptedBrowserReadAndInsufficientSpacePreserveResumableBytes() {
        interruptPrefix(7);
        AtomicBoolean stopped = new AtomicBoolean();
        assertThrows(TransferStore.Paused.class, () -> store().importSelection(SPEC, new ByteArrayInputStream(DATA),
                stopped, (n, verifying) -> { if (n > 0 && !verifying) stopped.set(true); }));
        TransferStore tight = new TransferStore(tmp.getRoot(), ignored -> SPEC.bytes + TransferStore.FREE_RESERVE);
        assertThrows(TransferStore.Problem.class, () ->
                tight.importSelection(SPEC, new ByteArrayInputStream(DATA), new AtomicBoolean(), SILENT));
        assertFalse(store().completed(SPEC).exists());
        assertFalse(new File(tmp.getRoot(), "browser-selection.tmp").exists());
        assertEquals(7, store().partialBytes(SPEC));
    }

    @Test public void browserImportHashesTheBytesInThePrivateStage() {
        File stage = new File(tmp.getRoot(), "browser-selection.tmp");
        byte[] altered = DATA.clone();
        altered[0] ^= 1;
        assertThrows(TransferStore.Problem.class, () -> store().importSelection(SPEC, new ByteArrayInputStream(DATA),
                new AtomicBoolean(), (n, verifying) -> {
                    if (verifying && n == 0) {
                        try { Files.write(stage.toPath(), altered); }
                        catch (IOException e) { throw new AssertionError(e); }
                    }
                }));
        assertFalse(stage.exists());
        assertFalse(store().completed(SPEC).exists());
    }

    @Test public void fullResponseVerifiesBeforeInstallAndRechecksCachedBytes() throws Exception {
        assertArrayEquals(DATA, Files.readAllBytes(get((offset, etag) -> {
            assertEquals(0, offset); assertNull(etag); return full(DATA);
        }).toPath()));
        assertEquals(store().completed(SPEC), get((offset, etag) -> { throw new AssertionError("Unnecessary network"); }));
        byte[] modified = DATA.clone(); modified[0] ^= 1;
        Files.write(store().completed(SPEC).toPath(), modified);
        assertFalse(store().verifyCache(SPEC, new AtomicBoolean(), SILENT));
        assertArrayEquals(DATA, Files.readAllBytes(get((offset, etag) -> full(DATA)).toPath()));
    }
    @Test public void restartedProcessResumesExactRangeWithStrongValidator() throws Exception {
        interruptPrefix(9);
        List<Long> offsets = new ArrayList<>();
        File f = get((offset, validator) -> {
            offsets.add(offset); assertEquals(TAG, validator);
            if (offset == 9) return range(9, 19, TAG);
            assertEquals(20, offset); return range(20, DATA.length - 1, TAG);
        });
        assertEquals(Arrays.asList(9L,20L), offsets);
        assertArrayEquals(DATA, Files.readAllBytes(f.toPath()));
        assertEquals(0, store().partialBytes(SPEC));
    }
    @Test public void full200ResponseToRangeReplacesPartialWithoutAppending() throws Exception {
        interruptPrefix(7);
        File f = get((o, e) -> { assertEquals(7, o); return full(DATA); });
        assertArrayEquals(DATA, Files.readAllBytes(f.toPath()));
    }
    @Test public void malformedOffsetsTotalsAndChangedValidatorsRestartFromZero() throws Exception {
        for (TransferStore.Response bad : Arrays.asList(
                range(7, DATA.length - 1, "\"changed\""), range(6, DATA.length - 1,TAG),
                response(206, DATA, "ETag",TAG,"Content-Range","bytes 7-10/12345"),
                response(206, DATA, "ETag",TAG,"Content-Range","bytes 7-99/" + DATA.length),
                response(206, DATA, "ETag","W/" + TAG,"Content-Range","bytes 7-10/" + DATA.length),
                response(416, new byte[0]))) {
            store().delete(SPEC);
            interruptPrefix(7);
            List<Long> offsets = new ArrayList<>();
            File f = get((offset, tag) -> {
                offsets.add(offset);
                if (offset == 7) return bad;
                assertNull(tag); return full(DATA);
            });
            assertEquals(Arrays.asList(7L,0L), offsets);
            assertArrayEquals(DATA, Files.readAllBytes(f.toPath()));
        }
    }
    @Test public void unrequested206And416FailWithoutActivatingContent() {
        for (TransferStore.Response r : Arrays.asList(range(0, DATA.length - 1,TAG), response(416, DATA))) {
            assertThrows(TransferStore.Problem.class, () -> get((o, e) -> r));
            assertFalse(store().completed(SPEC).exists());
        }
    }
    @Test public void invalidFullResponseLengthOrEncodingRejectsBeforeWrite() {
        for (TransferStore.Response r : Arrays.asList(
                response(200, DATA, "Content-Length", "3"),
                response(200, DATA, "Content-Length", "999999999999999999999"),
                response(200, DATA, "Content-Encoding", "gzip"),
                response(200, DATA, "Content-Range", "bytes 0-19/20"))) {
            assertThrows(TransferStore.Problem.class, () -> get((o,e) -> r));
            assertFalse(store().completed(SPEC).exists()); assertEquals(0,store().partialBytes(SPEC));
        }
    }
    @Test public void wrongByteCountOrDigestNeverActivatesStagedContent() {
        byte[] changed = DATA.clone(); changed[changed.length-1] ^= 1;
        for (byte[] invalid : Arrays.asList(changed, Arrays.copyOf(DATA, DATA.length+1))) {
            assertThrows(TransferStore.Problem.class, () -> get((o,e) -> response(200, invalid, "ETag",TAG)));
            assertFalse(store().completed(SPEC).exists()); assertEquals(0,store().partialBytes(SPEC));
        }
    }
    @Test public void interruptedTransferWithoutStrongValidatorIsDiscarded() {
        for (String weak : Arrays.asList(null, "", "W/"+TAG, "bad", "\"contains space\"")) {
            assertThrows(EOFException.class, () -> get((o,e) -> response(200,new byte[]{1,2,3},"ETag",weak)));
            assertEquals(0, store().partialBytes(SPEC)); assertFalse(store().completed(SPEC).exists());
        }
    }
    @Test public void canceledDownloadCanResumeAfterRestartOrBeDiscarded() throws Exception {
        byte[] large = new byte[150000]; new Random(59).nextBytes(large);
        TransferStore.Spec s = new TransferStore.Spec(large.length, digest(large));
        AtomicBoolean pause = new AtomicBoolean();
        assertThrows(TransferStore.Paused.class, () -> store().obtain(s, (o,e) -> response(200,large,"ETag",TAG), pause,
                (n, verify) -> { if (!verify && n > 0) pause.set(true); }));
        long saved = store().partialBytes(s);
        assertTrue(saved > 0 && saved < large.length); assertFalse(store().completed(s).exists());
        File f = store().obtain(s, (o,e) -> {
            assertEquals(saved,o); assertEquals(TAG,e);
            return response(206,Arrays.copyOfRange(large,(int)o,large.length),"ETag",TAG,"Content-Range",
                    "bytes " + o + "-" + (large.length-1) + "/" + large.length);
        },new AtomicBoolean(),SILENT);
        assertArrayEquals(large,Files.readAllBytes(f.toPath()));
        interruptPrefix(8); store().discard(SPEC);
        assertEquals(0,store().partialBytes(SPEC));
        assertTrue(f.isFile());
    }
    @Test public void verifiedCompletePartialIsRecoveredAfterInterruptedRename() throws Exception {
        Files.write(new File(tmp.getRoot(),SPEC.sha256+".part").toPath(),DATA);
        File f = get((o,e) -> { throw new AssertionError("Unexpected network"); });
        assertArrayEquals(DATA,Files.readAllBytes(f.toPath()));
    }
    @Test public void noSpaceFailsBeforeNetworkAndPreservesResumableBytes() {
        interruptPrefix(10);
        TransferStore low = new TransferStore(tmp.getRoot(),dir -> 1);
        assertThrows(TransferStore.Problem.class, () -> low.obtain(SPEC,(o,e) -> {
            throw new AssertionError("Network before disk preflight");
        },new AtomicBoolean(),SILENT));
        assertEquals(10,low.partialBytes(SPEC)); assertFalse(low.completed(SPEC).exists());
    }
    @Test public void rejectedIfRangeCanUseSpaceReclaimedByDiscardingOldPartial() throws Exception {
        interruptPrefix(7);
        long free = 2 * SPEC.bytes - 7 + TransferStore.FREE_RESERVE;
        TransferStore tight = new TransferStore(tmp.getRoot(), dir -> free);
        File f = tight.obtain(SPEC, (offset, validator) -> {
            assertEquals(7, offset);
            return full(DATA);
        }, new AtomicBoolean(), SILENT);
        assertArrayEquals(DATA, Files.readAllBytes(f.toPath()));
    }
    @Test public void denialOrUnavailablePublisherNeverInstallsErrorBody() {
        for (int s : Arrays.asList(401,403,404,429,500)) {
            assertThrows(TransferStore.Problem.class, () -> get((o,e) -> response(s,DATA)));
            assertFalse(store().completed(SPEC).exists());
        }
    }
}
