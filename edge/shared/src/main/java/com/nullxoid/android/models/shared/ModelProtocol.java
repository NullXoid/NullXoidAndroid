package com.nullxoid.android.models.shared;

import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;
import java.util.regex.Pattern;

/** The two installed applications agree on a specific, signed-in catalog artifact. */
public final class ModelProtocol {
    private ModelProtocol() {}

    public static final String EDGE = "com.nullxoid.android.edge";
    public static final String MODELS = "com.nullxoid.android.models";
    public static final String DOWNLOAD_ACTIVITY = MODELS + ".DownloadActivity";
    public static final String ACQUIRE = MODELS + ".ACQUIRE";
    public static final String HANDOFF = MODELS + ".HANDOFF";
    public static final String ID = "model_id";
    public static final String NONCE = "nonce";
    private static final int VERSION = 1;
    private static final Pattern REQUEST_ID = Pattern.compile("[0-9a-f]{32}");

    private static String suffix(String current) {
        if (EDGE.equals(current) || MODELS.equals(current)) return "";
        if ((EDGE + ".testbuild").equals(current) || (MODELS + ".testbuild").equals(current)) return ".testbuild";
        throw new IllegalArgumentException("Unknown app identity");
    }

    public static String edgePackage(String current) { return EDGE + suffix(current); }
    public static String modelsPackage(String current) { return MODELS + suffix(current); }

    public static boolean sameSigner(Context context, String target) {
        try {
            String current = context.getPackageName();
            String counterpart = current.equals(edgePackage(current)) ? modelsPackage(current) : edgePackage(current);
            return counterpart.equals(target) && context.getPackageManager().checkSignatures(current, target)
                    == PackageManager.SIGNATURE_MATCH;
        } catch (RuntimeException unavailable) {
            return false;
        }
    }

    public static boolean validNonce(String nonce) {
        return nonce != null && REQUEST_ID.matcher(nonce).matches();
    }

    public static Intent envelope(String action, ModelCatalog.Artifact artifact, String nonce) {
        if ((!ACQUIRE.equals(action) && !HANDOFF.equals(action)) || !validNonce(nonce)
                || artifact == null || artifact != ModelCatalog.byId(artifact.id)) {
            throw new IllegalArgumentException("Invalid model request");
        }
        return new Intent(action).putExtra("protocol", VERSION).putExtra("catalog", ModelCatalog.VERSION)
                .putExtra(ID, artifact.id).putExtra("revision", artifact.revision)
                .putExtra("size", artifact.bytes).putExtra("sha256", artifact.sha256).putExtra(NONCE, nonce);
    }

    public static boolean matches(Intent intent, String action, ModelCatalog.Artifact artifact, String nonce) {
        try {
            return intent != null && (ACQUIRE.equals(action) || HANDOFF.equals(action))
                    && action.equals(intent.getAction()) && validNonce(nonce) && artifact != null
                    && artifact == ModelCatalog.byId(artifact.id) && intent.getSelector() == null
                    && nonce.equals(intent.getStringExtra(NONCE)) && artifact.id.equals(intent.getStringExtra(ID))
                    && intent.getIntExtra("protocol", -1) == VERSION
                    && intent.getIntExtra("catalog", -1) == ModelCatalog.VERSION
                    && artifact.revision.equals(intent.getStringExtra("revision"))
                    && artifact.bytes == intent.getLongExtra("size", -1L)
                    && artifact.sha256.equals(intent.getStringExtra("sha256"));
        } catch (RuntimeException malformedExtras) {
            return false;
        }
    }

    public static Uri handoffUri(String downloaderPackage, ModelCatalog.Artifact artifact, String nonce) {
        if (!modelsPackage(downloaderPackage).equals(downloaderPackage) || !validNonce(nonce)
                || artifact == null || artifact != ModelCatalog.byId(artifact.id)) {
            throw new IllegalArgumentException("Invalid grant");
        }
        return new Uri.Builder().scheme("content").authority(downloaderPackage + ".files")
                .appendPath("handoff").appendPath(nonce).appendPath(artifact.id).build();
    }
}
