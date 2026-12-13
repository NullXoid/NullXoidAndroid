package com.nullxoid.android.edge.vault;

import static org.junit.Assert.*;

import com.nimbusds.jose.CompressionAlgorithm;
import com.nimbusds.jose.EncryptionMethod;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWEAlgorithm;
import com.nimbusds.jose.JWEHeader;
import com.nimbusds.jose.JWEObject;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.DirectEncrypter;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FilterOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Arrays;
import java.util.concurrent.CancellationException;
import java.util.concurrent.atomic.AtomicInteger;
import javax.crypto.spec.SecretKeySpec;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

public class VaultArchiveTest {
    private static final int BLOCK = 1024 * 1024;
    @Rule public final TemporaryFolder folder = new TemporaryFolder();
    private File source;
    private File target;
    private final byte[] secret = VaultArchive.newSecret();
    private final byte[] master = VaultArchive.newSecret();

    @Before public void paths() throws IOException {
        source = new File(folder.newFolder("source-install"), "content.db");
        target = new File(folder.newFolder("fresh-install"), "content.db");
    }

    private byte[] export(int size) throws IOException {
        byte[] opaqueSnapshot = new byte[size];
        new SecureRandom().nextBytes(opaqueSnapshot);
        Files.write(source.toPath(), opaqueSnapshot);
        ByteArrayOutputStream destination = new ByteArrayOutputStream();
        VaultArchive.write(destination, secret, master, source);
        return destination.toByteArray();
    }

    private void reject(byte[] archive, byte[] code) throws Exception {
        assertThrows(IOException.class, () ->
                VaultArchive.read(new ByteArrayInputStream(archive), code, target));
        assertFalse("failed restore left a staged database", target.exists());
    }

    @Test public void portableAcrossDirectoriesWithOnlyRecoveryCode() throws Exception {
        byte[] bytes = export(BLOCK + 83);
        int offset = ByteBuffer.wrap(bytes, 8, 4).getInt() + 12;
        assertEquals(BLOCK + 83, bytes.length - offset);
        String display = VaultArchive.formatSecret(secret);
        byte[] entered = VaultArchive.parseSecret(display.toLowerCase(java.util.Locale.ROOT));
        byte[] recovered = VaultArchive.read(new ByteArrayInputStream(bytes), entered, target);
        assertTrue("wrong master recovered", MessageDigest.isEqual(master, recovered));
        assertTrue("wrong database recovered", Arrays.equals(Files.readAllBytes(source.toPath()),
                Files.readAllBytes(target.toPath())));
    }

    @Test public void newEnvelopeUsesFreshNonceAndDoesNotExposeMaster() throws Exception {
        byte[] first = export(512);
        ByteArrayOutputStream destination = new ByteArrayOutputStream();
        VaultArchive.write(destination, secret, master, source);
        byte[] second = destination.toByteArray();
        assertFalse("reused a recovery envelope", Arrays.equals(first, second));
        for (int start = 0; start <= first.length - master.length; start++) {
            assertFalse("raw master found in archive", MessageDigest.isEqual(
                    Arrays.copyOfRange(first, start, start + master.length), master));
        }
    }

    @Test public void wrongCodeAndCorruptedHeaderFailBeforeWriting() throws Exception {
        byte[] archive = export(250);
        reject(archive, VaultArchive.newSecret());
        int manifestEnd = 12 + ByteBuffer.wrap(archive, 8, 4).getInt();
        byte[] changedTag = archive.clone();
        changedTag[manifestEnd - 5] = changedTag[manifestEnd - 5] == 'a' ? (byte)'b' : (byte)'a';
        reject(changedTag, secret);
        archive[0] ^= 1;
        reject(archive, secret);
    }

    @Test public void changedReorderedShortAndExtendedDatabaseRollBackStaging() throws Exception {
        byte[] original = export(BLOCK * 2 + 7);
        int body = 12 + ByteBuffer.wrap(original, 8, 4).getInt();
        byte[] changed = original.clone();
        changed[body + BLOCK + 7] ^= 1;
        reject(changed, secret);
        changed = original.clone();
        System.arraycopy(original, body + BLOCK, changed, body, BLOCK);
        System.arraycopy(original, body, changed, body + BLOCK, BLOCK);
        reject(changed, secret);
        reject(Arrays.copyOf(original, original.length - 1), secret);
        reject(Arrays.copyOf(original, original.length + 1), secret);
    }

    @Test public void failedProviderDoesNotOverwriteExistingTarget() throws Exception {
        byte[] archive = export(4096);
        byte[] existing = {1, 3, 7};
        Files.write(target.toPath(), existing);
        assertThrows(IOException.class, () ->
                VaultArchive.read(new ByteArrayInputStream(archive), secret, target));
        assertArrayEquals(existing, Files.readAllBytes(target.toPath()));
        Files.delete(target.toPath());
        InputStream interruptedProvider = new ByteArrayInputStream(archive) {
            @Override public int read(byte[] b, int off, int len) {
                if (pos >= 12 + ByteBuffer.wrap(archive, 8, 4).getInt()) return 0;
                return super.read(b, off, len);
            }
        };
        assertThrows(IOException.class, () -> VaultArchive.read(interruptedProvider, secret, target));
        assertFalse(target.exists());
    }

    @Test public void sparseOversizeExportAndOversizeManifestFailBounded() throws Exception {
        try (RandomAccessFile db = new RandomAccessFile(source, "rw")) {
            db.setLength(VaultArchive.MAX_DATABASE_BYTES + 1L);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThrows(IOException.class, () -> VaultArchive.write(out, secret, master, source));
        assertEquals(0, out.size());
        byte[] tooLarge = ByteBuffer.allocate(12).put("NXEDGEB1".getBytes(StandardCharsets.US_ASCII))
                .putInt(Integer.MAX_VALUE).array();
        reject(tooLarge, secret);
    }

    @Test public void refusesPlainSqliteBeforeWritingAnything() throws Exception {
        Files.write(source.toPath(), "SQLite format 3\0synthetic entry".getBytes(StandardCharsets.US_ASCII));
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        assertThrows(IOException.class, () -> VaultArchive.write(out, secret, master, source));
        assertEquals(0, out.size());
    }

    @Test public void changedSnapshotDuringExportRaisesError() throws Exception {
        Files.write(source.toPath(), new byte[500]);
        FilterOutputStream changingDestination = new FilterOutputStream(new ByteArrayOutputStream()) {
            @Override public void write(byte[] bytes, int off, int len) throws IOException {
                try (RandomAccessFile db = new RandomAccessFile(source, "rw")) {
                    db.seek(499);
                    db.write(1);
                }
                out.write(bytes, off, len);
            }
        };
        assertThrows(IOException.class, () -> VaultArchive.write(changingDestination, secret, master, source));
    }

    @Test public void lockDuringManifestHashStopsBeforeWriting() throws Exception {
        Files.write(source.toPath(), new byte[BLOCK + 1]);
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        AtomicInteger checks = new AtomicInteger();
        assertThrows(CancellationException.class, () -> VaultArchive.write(out, secret, master, source, () -> {
            if (checks.incrementAndGet() == 3) throw new CancellationException();
        }));
        assertEquals(0, out.size());
    }

    @Test public void rejectsUnrecognizedAuthenticatedVersionAndCompressedProfiles() throws Exception {
        JWEHeader.Builder header = new JWEHeader.Builder(JWEAlgorithm.DIR, EncryptionMethod.A256GCM)
                .type(new JOSEObjectType("nullxoid-vault-backup-v1"));
        byte[] current = ByteBuffer.allocate(76).putInt(1).putLong(1).put(master)
                .put(MessageDigest.getInstance("SHA-256").digest(new byte[]{0})).array();
        // The control verifies that only the version or compression change causes rejection.
        byte[] recovered = VaultArchive.read(new ByteArrayInputStream(frame(header.build(), current)),
                secret, target);
        assertTrue(MessageDigest.isEqual(master, recovered));
        Files.delete(target.toPath());
        byte[] future = current.clone();
        ByteBuffer.wrap(future).putInt(99);
        reject(frame(header.build(), future), secret);
        reject(frame(new JWEHeader.Builder(JWEAlgorithm.DIR, EncryptionMethod.A256GCM)
                .type(new JOSEObjectType("nullxoid-vault-backup-v1")).customParam("future", true).build(), current), secret);
        reject(frame(header.compressionAlgorithm(CompressionAlgorithm.DEF).build(), current), secret);
    }

    private byte[] frame(JWEHeader header, byte[] manifest) throws Exception {
        JWEObject envelope = new JWEObject(header, new Payload(manifest));
        envelope.encrypt(new DirectEncrypter(new SecretKeySpec(secret, "AES")));
        byte[] compact = envelope.serialize().getBytes(StandardCharsets.US_ASCII);
        return ByteBuffer.allocate(12 + compact.length + 1)
                .put("NXEDGEB1".getBytes(StandardCharsets.US_ASCII))
                .putInt(compact.length).put(compact).put((byte)0).array();
    }

    @Test public void acceptsGroupedRecoveryCodeAndRequiresAllDigits() {
        String grouped = VaultArchive.formatSecret(secret);
        assertEquals(71, grouped.length());
        assertTrue(MessageDigest.isEqual(secret, VaultArchive.parseSecret(grouped.replace('-', ' '))));
        assertThrows(IllegalArgumentException.class, () -> VaultArchive.parseSecret(grouped.substring(1)));
        assertThrows(IllegalArgumentException.class, () -> VaultArchive.parseSecret(grouped + "0"));
        assertThrows(IllegalArgumentException.class, () -> VaultArchive.parseSecret("Z" + grouped.substring(1)));
    }
}
