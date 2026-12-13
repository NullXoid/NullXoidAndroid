package com.nullxoid.android.edge

import android.app.Activity
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Process
import com.nullxoid.android.models.shared.ModelCatalog
import com.nullxoid.android.models.shared.ModelProtocol
import java.io.IOException
import java.security.SecureRandom

/** Process-local request. Rotation retains it; process restart and every result invalidate it. */
internal class ModelHandoff(private val context: Context) {
    private val modelsPackage = ModelProtocol.modelsPackage(context.packageName)
    private val random = SecureRandom()
    private data class Pending(val artifact: ModelCatalog.Artifact, val nonce: String)
    private var pending: Pending? = null

    @Synchronized fun begin(artifact: ModelCatalog.Artifact): Intent {
        check(pending == null)
        require(artifact === ModelCatalog.byId(artifact.id))
        if (!ModelProtocol.sameSigner(context, modelsPackage)) {
            throw IOException("Install the matching signed NullXoid Models app, or import a model file.")
        }
        val component = ComponentName(modelsPackage, ModelProtocol.DOWNLOAD_ACTIVITY)
        val activity = try { context.packageManager.getActivityInfo(component, 0) }
        catch (_: PackageManager.NameNotFoundException) { null }
        if (activity == null || !activity.enabled || !activity.exported) {
            throw IOException("The matching NullXoid Models downloader is unavailable.")
        }
        val bytes = ByteArray(16).also(random::nextBytes)
        val hex = "0123456789abcdef"
        val nonce = buildString(32) {
            for (b in bytes) {
                append(hex[(b.toInt() and 255) ushr 4])
                append(hex[b.toInt() and 15])
            }
        }
        val intent = ModelProtocol.envelope(ModelProtocol.ACQUIRE, artifact, nonce).setComponent(component)
        pending = Pending(artifact, nonce)
        return intent
    }

    @Synchronized fun cancel() { pending = null }

    @Synchronized fun consume(resultCode: Int, data: Intent?): Pair<ModelCatalog.Artifact, Uri> {
        val request = pending
        pending = null
        if (resultCode != Activity.RESULT_OK) throw IOException("Model download cancelled.")
        if (request == null || data == null || !ModelProtocol.sameSigner(context, modelsPackage)) {
            throw IOException("The downloader response could not be verified. Request the model again.")
        }
        val artifact = request.artifact
        val nonce = request.nonce
        val uri = ModelProtocol.handoffUri(modelsPackage, artifact, nonce)
        val expectedExtras = ModelProtocol.envelope(ModelProtocol.HANDOFF, artifact, nonce).extras?.keySet()
        val grants = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or
            Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION
        val provider = context.packageManager.resolveContentProvider(requireNotNull(uri.authority), 0)
        val clip = data.clipData
        val clipMatches = clip == null || (clip.itemCount == 1 && clip.getItemAt(0).let {
            it.uri == uri && it.intent == null && it.text == null && it.htmlText == null
        } && clip.description.extras?.isEmpty != false)
        val pid = Process.myPid()
        val uid = Process.myUid()
        if (!ModelProtocol.matches(data, ModelProtocol.HANDOFF, artifact, nonce) ||
            data.extras?.keySet() != expectedExtras || data.data != uri || !clipMatches ||
            (data.flags and grants) != Intent.FLAG_GRANT_READ_URI_PERMISSION ||
            provider?.packageName != modelsPackage || provider.name != ModelProtocol.MODELS + ".HandoffProvider" ||
            provider.exported || provider.authority != uri.authority ||
            context.checkUriPermission(uri, pid, uid, Intent.FLAG_GRANT_READ_URI_PERMISSION)
                != PackageManager.PERMISSION_GRANTED ||
            context.checkUriPermission(uri, pid, uid, Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                == PackageManager.PERMISSION_GRANTED) {
            throw IOException("The downloader response or file grant did not match the requested model.")
        }
        return artifact to uri
    }
}
