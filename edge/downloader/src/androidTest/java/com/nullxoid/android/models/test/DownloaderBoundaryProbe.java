package com.nullxoid.android.models.test;

import android.app.Activity;
import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.net.TrafficStats;
import android.net.Uri;
import android.os.Bundle;
import android.os.Process;
import android.os.SystemClock;
import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.File;
import java.io.FileInputStream;
import java.io.RandomAccessFile;
import java.io.DataInputStream;
import java.lang.reflect.Method;
import java.io.FileNotFoundException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.security.KeyStore;
import java.util.Arrays;
import javax.crypto.KeyGenerator;

/** Test APK entry point targeted at the Java-only downloader, using only Android framework APIs. */
public final class DownloaderBoundaryProbe extends Instrumentation {
    private static final String EDGE = "com.nullxoid.android.edge.testbuild";
    private static final String MODELS = "com.nullxoid.android.models.testbuild";
    private static final String ALIAS = "nullxoid.test.model-boundary";
    private String nonce, modelId, meterPort;
    private boolean browserUi;

    @Override public void onCreate(Bundle args) {
        super.onCreate(args);
        nonce = args.getString("nonce");
        modelId = args.getString("model_id");
        meterPort = args.getString("meter_port");
        browserUi = "browser-ui".equals(args.getString("scenario"));
        start();
    }

    @Override public void onStart() {
        Bundle result = new Bundle();
        if (browserUi) {
            String outcome = new BrowserDownloadCheck(this).run();
            result.putString("browser_ui", outcome);
            finish("PASS".equals(outcome) ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
            return;
        }
        File synthetic = null;
        boolean passed = false;
        try {
            Context context = getTargetContext();
            ApplicationInfo edge = context.getPackageManager().getApplicationInfo(EDGE, 0);
            require(MODELS.equals(context.getPackageName()));
            require(Process.myUid() == context.getApplicationInfo().uid && Process.myUid() != edge.uid);
            require(nonce != null && nonce.matches("[0-9a-f]{32}"));
            require(modelId != null && modelId.matches("[a-z0-9-]{1,80}"));
            measureControl(result);
            File fixture = new File(edge.dataDir, "no_backup/vault/boundary-probe.bin");
            try (FileInputStream source = new FileInputStream(fixture)) {
                throw new AssertionError("Cross-UID vault file opened");
            } catch (FileNotFoundException expected) {
                // Edge checked the file exists before launching this probe.
            }
            KeyStore keys = KeyStore.getInstance("AndroidKeyStore");
            keys.load(null);
            require(!keys.containsAlias(ALIAS) && keys.getKey(ALIAS, null) == null);
            KeyGenerator generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
            generator.init(new KeyGenParameterSpec.Builder(ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build());
            require(generator.generateKey().getEncoded() == null && keys.containsAlias(ALIAS));
            Uri uri = new Uri.Builder().scheme("content").authority(MODELS + ".files")
                    .appendPath("handoff").appendPath(nonce).appendPath(modelId).build();
            context.grantUriPermission(EDGE, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION);
            // Edge first verifies that an OS grant with no recorded offer exposes no file.
            awaitAndRemove(new File(context.getFilesDir(), "model-boundary-register"), 60000);
            ClassLoader target = context.getClassLoader();
            Class<?> catalog = target.loadClass("com.nullxoid.android.models.shared.ModelCatalog");
            Object artifact = catalog.getMethod("byId", String.class).invoke(null, modelId);
            require(artifact != null);
            Class<?> type = artifact.getClass();
            String digest = (String) type.getField("sha256").get(artifact);
            long size = type.getField("bytes").getLong(artifact);
            require(digest.matches("[0-9a-f]{64}") && size > 0 && size <= 320L * 1024 * 1024);
            File dir = new File(context.getNoBackupFilesDir(), "models");
            require(dir.mkdir() || dir.isDirectory());
            File file = new File(dir, digest + ".litertlm");
            require(file.createNewFile());
            synthetic = file;
            try (RandomAccessFile sparse = new RandomAccessFile(file, "rw")) {
                sparse.setLength(size);
                sparse.write(new byte[] { 78, 88, 70, 88 });
            }

            // The fixture simulates an already-filled cache entirely in this test UID. Invoke the
            // app's own package-private one-time offer method without adding an exported test hook.
            Class<?> provider = target.loadClass("com.nullxoid.android.models.HandoffProvider");
            Method issue = provider.getDeclaredMethod("issue", Context.class, type, String.class, String.class);
            issue.setAccessible(true);
            require(uri.equals(issue.invoke(null, context, artifact, nonce, EDGE)));
            require(new File(context.getFilesDir(), "model-boundary-offered").createNewFile());
            awaitAndRemove(new File(context.getFilesDir(), "model-boundary-done"), 150000);
            passed = true;
        } catch (Exception | AssertionError failure) {
            result.putString("boundary", "FAILED " + failure.getClass().getSimpleName());
        } finally {
            if (synthetic != null) {
                try (RandomAccessFile discard = new RandomAccessFile(synthetic, "rw")) {
                    discard.setLength(0);
                } catch (Exception failure) { passed = false; }
                if (!synthetic.delete()) passed = false;
            }
        }
        if (passed) result.putString("boundary", "PASS");
        finish(passed ? Activity.RESULT_OK : Activity.RESULT_CANCELED, result);
    }

    /** The guest reaches the runner's loopback listener through the emulator network interface. */
    private void measureControl(Bundle result) throws Exception {
        int uid = Process.myUid();
        long rx0 = TrafficStats.getUidRxBytes(uid);
        long tx0 = TrafficStats.getUidTxBytes(uid);
        if (rx0 < 0 || tx0 < 0) {
            result.putString("models_meter", "UNSUPPORTED");
            throw new AssertionError("Downloader counters unavailable");
        }
        int port = Integer.parseInt(meterPort);
        require(port >= 1024 && port <= 65535);
        byte[] block = new byte[32768];
        Arrays.fill(block, (byte) 'A');
        result.putString("models_meter", "CONTROL_CONNECTION_FAILED");
        long started = SystemClock.elapsedRealtime();
        try (Socket socket = new Socket()) {
            InetAddress runner = InetAddress.getByAddress(new byte[] {10, 0, 2, 2});
            socket.connect(new InetSocketAddress(runner, port), 5000);
            socket.setSoTimeout(5000);
            socket.getOutputStream().write(block);
            new DataInputStream(socket.getInputStream()).readFully(block);
        }
        for (byte value : block) require(value == (byte) 'B');
        long rx, tx;
        long limit = SystemClock.elapsedRealtime() + 10000;
        do {
            long nowRx = TrafficStats.getUidRxBytes(uid);
            long nowTx = TrafficStats.getUidTxBytes(uid);
            if (nowRx < 0 || nowTx < 0) {
                result.putString("models_meter", "UNSUPPORTED");
                throw new AssertionError("Downloader counters unavailable");
            }
            rx = nowRx - rx0;
            tx = nowTx - tx0;
            if (rx < 0 || tx < 0) {
                result.putString("models_meter", "NONMONOTONIC");
                throw new AssertionError("Downloader counters decreased");
            }
            if (rx >= block.length && tx >= block.length) break;
            SystemClock.sleep(200);
        } while (SystemClock.elapsedRealtime() < limit);
        result.putString("models_meter", "rx_bytes=" + rx + " tx_bytes=" + tx
                + " elapsed_ms=" + (SystemClock.elapsedRealtime() - started));
        require(rx >= block.length && tx >= block.length);
    }

    private static void awaitAndRemove(File flag, long timeout) {
        long end = SystemClock.elapsedRealtime() + timeout;
        while (!flag.isFile() && SystemClock.elapsedRealtime() < end) SystemClock.sleep(100);
        require(flag.delete());
    }

    private static void require(boolean value) {
        if (!value) throw new AssertionError("Boundary check failed");
    }
}
