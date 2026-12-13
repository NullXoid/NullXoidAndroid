package com.nullxoid.android.edge.vault;

import com.nimbusds.jose.EncryptionMethod;
import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JOSEObjectType;
import com.nimbusds.jose.JWEAlgorithm;
import com.nimbusds.jose.JWEHeader;
import com.nimbusds.jose.JWEObject;
import com.nimbusds.jose.Payload;
import com.nimbusds.jose.crypto.DirectDecrypter;
import com.nimbusds.jose.crypto.DirectEncrypter;
import com.nimbusds.jose.util.JSONObjectUtils;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InterruptedIOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.channels.Channels;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.text.ParseException;
import java.util.Arrays;
import java.util.Base64;
import java.util.Map;
import javax.crypto.spec.SecretKeySpec;

/**
 * Portable recovery for a closed, checkpointed SQLCipher snapshot. A compact JWE under the user's
 * random recovery key wraps the master key, version, exact length and ordered ciphertext digests.
 * Each database block must match the authenticated manifest before it can be written to staging.
 * Device-specific Keystore material, model weights and plaintext database pages never enter this
 * format. The caller owns both streams and validates the restored database before activation.
 */
public final class VaultArchive {
    public static final long MAX_DATABASE_BYTES = 256L * 1024 * 1024;
    private static final int BLOCK_SIZE = 1024 * 1024;
    private static final int KEY_SIZE = 32;
    private static final int DIGEST_SIZE = 32;
    private static final int VERSION = 1;
    private static final byte[] MAGIC = "NXEDGEB1".getBytes(StandardCharsets.US_ASCII);
    private static final byte[] PLAIN_SQLITE = "SQLite format 3\0".getBytes(StandardCharsets.US_ASCII);
    private static final int FIXED_FIELDS = Integer.BYTES + Long.BYTES + KEY_SIZE;
    private static final int MAX_JWE = 16 * 1024;
    public static final long MAX_ARCHIVE_BYTES =
            MAX_DATABASE_BYTES + MAGIC.length + Integer.BYTES + MAX_JWE;
    private static final String TYPE = "nullxoid-vault-backup-v1";
    private static final char[] HEX = "0123456789ABCDEF".toCharArray();
    private static final SecureRandom RANDOM = new SecureRandom();

    private VaultArchive() {}

    public static byte[] newSecret() {
        byte[] secret = new byte[KEY_SIZE];
        RANDOM.nextBytes(secret);
        return secret;
    }

    public static String formatSecret(byte[] secret) {
        requireKey(secret);
        char[] code = new char[KEY_SIZE * 2 + 7];
        int at = 0;
        try {
            for (int i = 0; i < secret.length; i++) {
                if (i > 0 && i % 4 == 0) code[at++] = '-';
                code[at++] = HEX[(secret[i] & 255) >>> 4];
                code[at++] = HEX[secret[i] & 15];
            }
            return new String(code);
        } finally {
            Arrays.fill(code, '\0');
        }
    }

    public static byte[] parseSecret(String code) {
        if (code == null || code.length() > 128) throw badCode();
        byte[] key = new byte[KEY_SIZE];
        int digits = 0;
        boolean valid = false;
        try {
            for (int i = 0; i < code.length(); i++) {
                char c = code.charAt(i);
                if (c == '-' || c == ' ' || c == '\r' || c == '\n' || c == '\t') continue;
                int value = Character.digit(c, 16);
                if (c > 127 || value < 0 || digits >= 2 * KEY_SIZE) throw badCode();
                int index = digits / 2;
                key[index] = (byte) ((key[index] << 4) | value);
                digits++;
            }
            if (digits != 2 * KEY_SIZE) throw badCode();
            valid = true;
            return key;
        } finally {
            if (!valid) Arrays.fill(key, (byte) 0);
        }
    }

    private static IllegalArgumentException badCode() {
        return new IllegalArgumentException("Enter the full 64-digit recovery code.");
    }

    private static void requireKey(byte[] key) {
        if (key == null || key.length != KEY_SIZE) throw badCode();
    }

    private static int manifestLength(long bytes) throws IOException {
        if (bytes < 1 || bytes > MAX_DATABASE_BYTES) {
            throw new IOException("Unsupported backup database size (maximum 256 MiB).");
        }
        long blocks = (bytes + BLOCK_SIZE - 1) / BLOCK_SIZE;
        return FIXED_FIELDS + (int) blocks * DIGEST_SIZE;
    }

    private static MessageDigest sha256() {
        try { return MessageDigest.getInstance("SHA-256"); }
        catch (NoSuchAlgorithmException impossible) { throw new AssertionError(impossible); }
    }

    private static void readExactly(InputStream in, byte[] buffer, int length) throws IOException {
        int offset = 0;
        while (offset < length) {
            if (Thread.currentThread().isInterrupted()) throw new InterruptedIOException();
            int got = in.read(buffer, offset, length - offset);
            if (got <= 0 || got > length - offset) throw new EOFException("Incomplete backup data.");
            offset += got;
        }
    }

    private static IOException invalid() {
        return new IOException("Recovery code is incorrect or the backup is damaged.");
    }

    // This vault requires a fully encrypted SQLCipher header. Catch plain SQLite at the boundary.
    private static void checkDatabaseHeader(byte[] firstBlock, int size) throws IOException {
        if (size < PLAIN_SQLITE.length) return;
        for (int i = 0; i < PLAIN_SQLITE.length; i++) {
            if (firstBlock[i] != PLAIN_SQLITE[i]) return;
        }
        throw new IOException("A fully encrypted database is required.");
    }

    /** Holds one ciphertext block in memory. The second pass also detects changes during export. */
    private static void copyVerified(InputStream in, OutputStream out, long size,
                                     ByteBuffer manifest, byte[] block) throws IOException {
        byte[] expected = new byte[DIGEST_SIZE];
        MessageDigest digest = sha256();
        for (long left = size; left > 0; left -= BLOCK_SIZE) {
            int n = (int) Math.min(left, BLOCK_SIZE);
            readExactly(in, block, n);
            if (left == size) checkDatabaseHeader(block, n);
            manifest.get(expected);
            digest.update(block, 0, n);
            if (!MessageDigest.isEqual(expected, digest.digest())) throw invalid();
            out.write(block, 0, n);
        }
        if (in.read() != -1) throw invalid();
    }

    public static void write(OutputStream out, byte[] secret, byte[] master, File encryptedDatabase)
            throws IOException {
        write(out, secret, master, encryptedDatabase, () -> {});
    }

    static void write(OutputStream out, byte[] secret, byte[] master, File encryptedDatabase,
                      Runnable checkActive) throws IOException {
        requireKey(secret);
        requireKey(master);
        checkActive.run();
        try (FileInputStream input = new FileInputStream(encryptedDatabase)) {
            long size = input.getChannel().size();
            ByteBuffer manifest = ByteBuffer.allocate(manifestLength(size));
            byte[] block = new byte[(int) Math.min(size, BLOCK_SIZE)];
            try {
                manifest.putInt(VERSION).putLong(size).put(master);
                MessageDigest digest = sha256();
                for (long left = size; left > 0; left -= BLOCK_SIZE) {
                    checkActive.run();
                    int n = (int) Math.min(left, BLOCK_SIZE);
                    readExactly(input, block, n);
                    if (left == size) checkDatabaseHeader(block, n);
                    digest.update(block, 0, n);
                    manifest.put(digest.digest());
                }
                if (input.read() != -1) throw invalid();
                checkActive.run();
                JWEHeader header = new JWEHeader.Builder(JWEAlgorithm.DIR, EncryptionMethod.A256GCM)
                        .type(new JOSEObjectType(TYPE)).build();
                JWEObject envelope = new JWEObject(header, new Payload(manifest.array()));
                envelope.encrypt(new DirectEncrypter(new SecretKeySpec(secret, "AES")));
                byte[] jwe = envelope.serialize().getBytes(StandardCharsets.US_ASCII);
                out.write(MAGIC);
                out.write(ByteBuffer.allocate(Integer.BYTES).putInt(jwe.length).array());
                out.write(jwe);
                input.getChannel().position(0);
                manifest.position(FIXED_FIELDS);
                copyVerified(input, out, size, manifest, block);
                out.flush();
            } catch (JOSEException err) {
                throw new IOException("Could not encrypt recovery information.");
            } finally {
                Arrays.fill(block, (byte) 0);
                Arrays.fill(manifest.array(), (byte) 0);
            }
        }
    }

    /** Limit parsing to the archive's compact, uncompressed direct-AES-GCM profile. */
    private static byte[] openManifest(InputStream in, byte[] secret) throws IOException {
        byte[] magic = new byte[MAGIC.length];
        readExactly(in, magic, magic.length);
        if (!Arrays.equals(magic, MAGIC)) throw new IOException("Unrecognized backup format.");
        byte[] length = new byte[Integer.BYTES];
        readExactly(in, length, length.length);
        int n = ByteBuffer.wrap(length).getInt();
        if (n < 1 || n > MAX_JWE) throw invalid();
        byte[] bytes = new byte[n];
        readExactly(in, bytes, n);
        String compact = new String(bytes, StandardCharsets.US_ASCII);
        String[] parts = compact.split("\\.", -1);
        if (parts.length != 5 || parts[0].length() > 256 || !parts[1].isEmpty()
                || parts[2].length() != 16 || parts[4].length() != 22) throw invalid();
        try {
            for (String part : parts) {
                byte[] raw = Base64.getUrlDecoder().decode(part);
                if (!Base64.getUrlEncoder().withoutPadding().encodeToString(raw).equals(part)) throw invalid();
            }
            // Check raw keys before JOSE dispatch, including unknown keys with a null value.
            String json = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
            Map<String, Object> header = JSONObjectUtils.parse(json);
            if (header == null || header.size() != 3 || !JWEAlgorithm.DIR.getName().equals(header.get("alg"))
                    || !EncryptionMethod.A256GCM.getName().equals(header.get("enc"))
                    || !TYPE.equals(header.get("typ"))) throw invalid();
            JWEObject envelope = JWEObject.parse(compact);
            envelope.decrypt(new DirectDecrypter(new SecretKeySpec(secret, "AES")));
            return envelope.getPayload().toBytes();
        } catch (ParseException | JOSEException | RuntimeException err) {
            throw invalid();
        }
    }

    /**
     * Writes into a fresh file under the caller's private staging directory. An existing path is
     * never touched. The recovered master is returned only after the entire archive is validated.
     */
    public static byte[] read(InputStream input, byte[] secret, File stagedEncryptedDatabase)
            throws IOException {
        requireKey(secret);
        Path path = stagedEncryptedDatabase.toPath();
        byte[] manifestBytes = openManifest(input, secret);
        byte[] master = new byte[KEY_SIZE];
        boolean created = false;
        boolean complete = false;
        try {
            if (manifestBytes.length < FIXED_FIELDS) throw invalid();
            ByteBuffer manifest = ByteBuffer.wrap(manifestBytes);
            if (manifest.getInt() != VERSION) throw new IOException("Unsupported recovery version.");
            long size = manifest.getLong();
            if (manifestLength(size) != manifestBytes.length) throw invalid();
            manifest.get(master);
            byte[] block = new byte[(int) Math.min(size, BLOCK_SIZE)];
            try (FileChannel file = FileChannel.open(path, StandardOpenOption.CREATE_NEW,
                    StandardOpenOption.WRITE)) {
                created = true;
                copyVerified(input, Channels.newOutputStream(file), size, manifest, block);
                file.force(true);
            } finally {
                Arrays.fill(block, (byte) 0);
            }
            complete = true;
            return master;
        } finally {
            Arrays.fill(manifestBytes, (byte) 0);
            if (!complete) {
                Arrays.fill(master, (byte) 0);
                if (created) Files.deleteIfExists(path);
            }
        }
    }
}
