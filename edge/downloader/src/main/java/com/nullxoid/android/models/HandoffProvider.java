package com.nullxoid.android.models;

import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.database.MatrixCursor;
import android.net.Uri;
import android.os.Binder;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.provider.OpenableColumns;
import android.provider.Settings;
import com.nullxoid.android.models.shared.ModelCatalog;
import com.nullxoid.android.models.shared.ModelProtocol;
import java.io.*;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.util.List;
import java.util.Map;

/** Only the paired Edge package can consume a registered, short-lived, read-only model URI. */
public final class HandoffProvider extends ContentProvider {
    private static final int READ = Intent.FLAG_GRANT_READ_URI_PERMISSION;
    private static final Object LOCK = new Object();
    private static SharedPreferences ledger(Context c) {
        return c.getSharedPreferences("deliveries", Context.MODE_PRIVATE);
    }
    private static int boot(Context c) {
        return Settings.Global.getInt(c.getContentResolver(), Settings.Global.BOOT_COUNT, -1);
    }
    static TransferStore store(Context c) {
        return new TransferStore(new File(c.getNoBackupFilesDir(), "models"));
    }
    static TransferStore.Spec spec(ModelCatalog.Artifact a) { return new TransferStore.Spec(a.bytes, a.sha256); }

    private static void revoke(Context c, Uri uri) {
        long identity = Binder.clearCallingIdentity();
        try { c.revokeUriPermission(uri, READ); }
        finally { Binder.restoreCallingIdentity(identity); }
    }
    static void revokeOffers(Context c, ModelCatalog.Artifact model) throws IOException {
        synchronized (LOCK) {
            SharedPreferences prefs = ledger(c);
            SharedPreferences.Editor edits = prefs.edit();
            for (Map.Entry<String, ?> entry : prefs.getAll().entrySet()) {
                Delivery d = Delivery.decode(entry.getValue());
                if (d != null && d.model == model && ModelProtocol.validNonce(entry.getKey())) {
                    revoke(c, ModelProtocol.handoffUri(c.getPackageName(), model, entry.getKey()));
                    edits.remove(entry.getKey());
                }
            }
            if (!edits.commit()) throw new IOException("Cannot clear model offers");
        }
    }

    static Uri issue(Context c, ModelCatalog.Artifact a, String nonce, String recipient) throws IOException {
        String edge = ModelProtocol.edgePackage(c.getPackageName());
        if (!edge.equals(recipient) || !ModelProtocol.sameSigner(c, edge) || !ModelProtocol.validNonce(nonce)) {
            throw new SecurityException("Invalid recipient");
        }
        Uri uri = ModelProtocol.handoffUri(c.getPackageName(), a, nonce);
        synchronized (LOCK) {
            SharedPreferences prefs = ledger(c);
            int boot = boot(c), live = 0;
            long now = SystemClock.elapsedRealtime();
            if (boot < 0) throw new IOException("Cannot establish offer lifetime");
            SharedPreferences.Editor editor = prefs.edit();
            for (Map.Entry<String, ?> e : prefs.getAll().entrySet()) {
                Delivery d = Delivery.decode(e.getValue());
                if (d == null || !d.active(boot, now)) {
                    editor.remove(e.getKey());
                    if (d != null && ModelProtocol.validNonce(e.getKey())) {
                        revoke(c, ModelProtocol.handoffUri(c.getPackageName(), d.model, e.getKey()));
                    }
                }
                else {
                    // The paired activity can be recreated after verification but before setResult.
                    if (e.getKey().equals(nonce)) {
                        if (a == d.model && edge.equals(d.recipient)) return uri;
                        throw new IOException("Offer already issued");
                    }
                    live++;
                }
            }
            if (live >= 32) throw new IOException("Too many pending offers");
            if (!editor.putString(nonce, new Delivery(edge, a, boot, now).encode()).commit()) {
                throw new IOException("Cannot record model offer");
            }
        }
        return uri;
    }
    @Override public boolean onCreate() { return true; }
    private ModelCatalog.Artifact model(Uri uri) {
        Context c = getContext();
        if (c == null || uri == null) throw new SecurityException("Invalid model URI");
        List<String> parts = uri.getPathSegments();
        if (parts.size() != 3 || !"handoff".equals(parts.get(0)) || !ModelProtocol.validNonce(parts.get(1))) {
            throw new SecurityException("Invalid model URI");
        }
        ModelCatalog.Artifact a = ModelCatalog.byId(parts.get(2));
        if (a == null || !ModelProtocol.handoffUri(c.getPackageName(), a, parts.get(1)).equals(uri)) {
            throw new SecurityException("Invalid model URI");
        }
        return a;
    }
    private void authorize(Uri uri, ModelCatalog.Artifact a) {
        Context c = getContext();
        String edge = ModelProtocol.edgePackage(c.getPackageName());
        int uid = Binder.getCallingUid();
        try {
            if (!edge.equals(getCallingPackage()) || uid != c.getPackageManager().getPackageUid(edge, 0)
                    || !ModelProtocol.sameSigner(c, edge)
                    || c.checkUriPermission(uri, Binder.getCallingPid(), uid, READ) != PackageManager.PERMISSION_GRANTED) {
                throw new SecurityException("Unauthorized model reader");
            }
        } catch (PackageManager.NameNotFoundException e) { throw new SecurityException("Unauthorized model reader"); }
        String nonce = uri.getPathSegments().get(1);
        Delivery delivery = Delivery.decode(ledger(c).getAll().get(nonce));
        if (delivery == null || delivery.model != a || !edge.equals(delivery.recipient)) {
            throw new SecurityException("Model offer unavailable");
        }
        if (!delivery.active(boot(c), SystemClock.elapsedRealtime())) {
            revoke(c, uri);
            ledger(c).edit().remove(nonce).apply();
            throw new SecurityException("Model offer expired");
        }
    }
    @Override public ParcelFileDescriptor openFile(Uri uri, String mode) throws FileNotFoundException {
        if (!"r".equals(mode)) throw new SecurityException("Read-only model");
        synchronized (LOCK) {
            ModelCatalog.Artifact a = model(uri);
            authorize(uri, a);
            Context c = getContext();
            File file = store(c).completed(spec(a));
            if (file.length() != a.bytes || !Files.isRegularFile(file.toPath(), LinkOption.NOFOLLOW_LINKS)) {
                throw new FileNotFoundException("Verified model unavailable");
            }
            ParcelFileDescriptor fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY);
            if (!ledger(c).edit().remove(uri.getPathSegments().get(1)).commit()) {
                try { fd.close(); } catch (IOException ignored) {}
                throw new FileNotFoundException("Model offer unavailable");
            }
            // Permission service calls run as the provider. The descriptor stays open for Edge.
            try { revoke(c, uri); }
            catch (RuntimeException failure) {
                try { fd.close(); } catch (IOException ignored) {}
                throw failure;
            }
            return fd;
        }
    }
    @Override public Cursor query(Uri uri, String[] projection, String selection, String[] args, String sort) {
        synchronized (LOCK) {
            ModelCatalog.Artifact a = model(uri);
            authorize(uri, a);
            if (selection != null || args != null || sort != null) throw new IllegalArgumentException("Unsupported query");
            String[] cols = projection == null ? new String[]{OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE} : projection;
            MatrixCursor c = new MatrixCursor(cols, 1);
            MatrixCursor.RowBuilder row = c.newRow();
            for (String col : cols) {
                if (OpenableColumns.DISPLAY_NAME.equals(col)) row.add(a.filename);
                else if (OpenableColumns.SIZE.equals(col)) row.add(a.bytes);
                else throw new IllegalArgumentException("Unsupported field");
            }
            return c;
        }
    }
    @Override public String getType(Uri uri) {
        model(uri);
        return "application/octet-stream";
    }
    @Override public Uri insert(Uri uri, ContentValues values) { throw new UnsupportedOperationException("Read only"); }
    @Override public int update(Uri uri, ContentValues values, String selection, String[] args) { throw new UnsupportedOperationException("Read only"); }
    @Override public int delete(Uri uri, String selection, String[] args) { throw new UnsupportedOperationException("Read only"); }
}
