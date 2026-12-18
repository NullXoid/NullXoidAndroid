package com.nullxoid.android.edge

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.net.TrafficStats
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Process
import android.os.SystemClock
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.nullxoid.android.edge.vault.VaultPhase
import com.nullxoid.android.models.shared.ModelCatalog
import com.nullxoid.android.models.shared.ModelProtocol
import java.io.ByteArrayInputStream
import java.io.DataInputStream
import java.io.SequenceInputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.IOException
import java.security.KeyStore
import java.security.MessageDigest
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.junit.Test
import org.junit.runner.RunWith

/** This test shares the Edge Java package so only test code can construct a tiny Model fixture. */
@RunWith(AndroidJUnit4::class)
class ModelBoundaryChecks {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context: Context get() = instrumentation.targetContext
    private val edge = "com.nullxoid.android.edge.testbuild"
    private val downloader = "com.nullxoid.android.models.testbuild"
    private val alias = "nullxoid.test.model-boundary"
    private val sentinel get() = File(context.noBackupFilesDir, "vault/boundary-probe.bin")
    private val challenge = byteArrayOf(70, 105, 120, 116, 117, 114, 101)
    private val read = Intent.FLAG_GRANT_READ_URI_PERMISSION
    private val artifact get() = ModelCatalog.MODELS.first()

    @Test fun launcherUsesEdgeArtwork() {
        val pm = context.packageManager
        val launcher = checkNotNull(pm.getLaunchIntentForPackage(edge)?.component)
        check(context.applicationInfo.icon == R.mipmap.ic_edge)
        val icon = pm.getActivityIcon(launcher)
        check(icon is AdaptiveIconDrawable)

        // Render only the public launcher resource, without starting or unlocking the app.
        fun pixels(layer: Drawable): IntArray {
            val bitmap = Bitmap.createBitmap(108, 108, Bitmap.Config.ARGB_8888)
            layer.setBounds(0, 0, 108, 108)
            layer.draw(Canvas(bitmap))
            return IntArray(108 * 108).also { bitmap.getPixels(it, 0, 108, 0, 0, 108, 108) }
        }
        val colors = pixels(icon)
        check(colors.any { Color.blue(it) > 160 && Color.green(it) < 95 })
        check(colors.any { Color.red(it) > 180 && Color.green(it) > 180 })
        if (Build.VERSION.SDK_INT >= 33) {
            val themed = pixels(checkNotNull(icon.monochrome))
            check(themed.any { Color.alpha(it) == 255 } && themed.any { Color.alpha(it) == 0 })
        }
    }

    @Test fun identitiesPermissionsAndPrivateFixture() {
        val pm = context.packageManager
        check(context.packageName == edge && Process.myUid() == context.applicationInfo.uid)
        check(pm.getApplicationInfo(downloader, 0).uid != Process.myUid())
        check(pm.checkPermission(Manifest.permission.INTERNET, edge) == PackageManager.PERMISSION_DENIED)
        check(pm.checkPermission(Manifest.permission.INTERNET, downloader) == PackageManager.PERMISSION_GRANTED)
        check(ModelProtocol.sameSigner(context, downloader))
        val info = pm.getPackageInfo(edge, PackageManager.GET_PROVIDERS or PackageManager.GET_SERVICES or
            PackageManager.GET_RECEIVERS or PackageManager.GET_ACTIVITIES)
        check(info.providers.orEmpty().none { it.exported })
        check(info.services.orEmpty().none { it.exported } && info.receivers.orEmpty().none { it.exported })
        check(info.activities.orEmpty().filter { it.exported }.map { it.name } == listOf(EdgeActivity::class.java.name))
        val provider = checkNotNull(pm.resolveContentProvider("$downloader.files", 0))
        check(provider.packageName == downloader && !provider.exported)

        // No device PIN is necessary to isolate two UIDs. M2 separately checks auth-bound keys.
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM).setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
        val key = generator.generateKey()
        check(key.encoded == null)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key)
        check(cipher.iv.size == 12)
        check(sentinel.parentFile!!.mkdirs() || sentinel.parentFile!!.isDirectory)
        sentinel.writeBytes(cipher.iv + cipher.doFinal(challenge))
    }

    @Test fun rejectMalformedAndUngrantedHandoffs() {
        val handler = ModelHandoff(context)
        fun request(): Pair<String, Intent> {
            val launch = handler.begin(artifact)
            check(launch.component?.packageName == downloader && launch.component?.className == ModelProtocol.DOWNLOAD_ACTIVITY)
            val nonce = requireNotNull(launch.getStringExtra(ModelProtocol.NONCE))
            check(ModelProtocol.matches(launch, ModelProtocol.ACQUIRE, artifact, nonce))
            return nonce to response(nonce)
        }
        // Even a syntactically perfect reply without an outstanding request is inert.
        rejected { handler.consume(Activity.RESULT_OK, response("0".repeat(32))) }
        val (first, complete) = request()
        check(!granted(requireNotNull(complete.data), read))
        rejected { handler.consume(Activity.RESULT_OK, complete) }
        val (second, badDigest) = request()
        check(first != second)
        badDigest.putExtra("sha256", "0".repeat(64))
        check(!ModelProtocol.matches(badDigest, ModelProtocol.HANDOFF, artifact, second))
        rejected { handler.consume(Activity.RESULT_OK, badDigest) }
        val (_, badId) = request()
        badId.putExtra(ModelProtocol.ID, "unknown-test-model")
        rejected { handler.consume(Activity.RESULT_OK, badId) }
        val (_, badAuthority) = request()
        badAuthority.data = Uri.parse("content://com.nullxoid.test.missing/models")
        rejected { handler.consume(Activity.RESULT_OK, badAuthority) }
        val (_, broad) = request()
        broad.addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PREFIX_URI_PERMISSION)
        rejected { handler.consume(Activity.RESULT_OK, broad) }
        val (_, wrongCaller) = request()
        wrongCaller.putExtra("private_context", true)
        rejected { handler.consume(Activity.RESULT_OK, wrongCaller) }
        val (_, cancelled) = request()
        rejected { handler.consume(Activity.RESULT_CANCELED, cancelled) }
        rejected { handler.consume(Activity.RESULT_OK, cancelled) }
        check(ModelStore.CATALOG.none { (context.applicationContext as EdgeApplication).store.installed(it) })
    }

    @Test fun acceptOnlyTheRequestedGrant() {
        check(context.packageName == edge && Process.myUid() == context.applicationInfo.uid)
        val started = SystemClock.elapsedRealtime()
        val before = ownTraffic()
        val handler = ModelHandoff(context)
        val nonce = requireNotNull(handler.begin(artifact).getStringExtra(ModelProtocol.NONCE))
        val reply = response(nonce)
        val uri = requireNotNull(reply.data)
        val rendezvous = File(context.filesDir, "model-boundary")
        check(rendezvous.mkdirs() || rendezvous.isDirectory)
        val request = File(rendezvous, "nonce")
        try {
            // The disposable runner forwards this public request ID to framework instrumentation
            // in the downloader UID. Neither APK has a test component or a grant bypass in production.
            val tmp = File(rendezvous, "pending")
            tmp.writeText(nonce + "\n" + artifact.id + "\n")
            check(tmp.renameTo(request))
            await("exact read grant from the model process", 60_000) { granted(uri, read) }
            check(!granted(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION))
            val sibling = ModelProtocol.handoffUri(downloader, ModelCatalog.MODELS.last(), nonce)
            check(!granted(sibling, read))
            var opened = false
            try {
                context.contentResolver.openInputStream(uri)?.use { opened = true }
            } catch (_: FileNotFoundException) { } catch (_: SecurityException) { }
            check(!opened)
            check(File(rendezvous, "unoffered-checked").createNewFile())
            val available = File(rendezvous, "available")
            await("normal one-time offer of synthetic file", 60_000) { available.isFile }
            val selected = handler.consume(Activity.RESULT_OK, reply)
            check(selected.first === artifact && selected.second == uri)
            rejected { handler.consume(Activity.RESULT_OK, reply) }
            val store = (context.applicationContext as EdgeApplication).store
            val model = ModelStore.CATALOG.first()
            var copied = 0L
            requireNotNull(context.contentResolver.openInputStream(selected.second)).use { source ->
                val marker = ByteArray(4)
                DataInputStream(source).readFully(marker)
                check(marker.contentEquals(byteArrayOf(78, 88, 70, 88)))
                check(!granted(uri, read))
                var replayed = false
                try { context.contentResolver.openInputStream(uri)?.use { replayed = true } }
                catch (_: FileNotFoundException) { } catch (_: SecurityException) { }
                check(!replayed)
                val fullStream = SequenceInputStream(ByteArrayInputStream(marker), source)
                rejected {
                    store.install(model, fullStream, { false }) { n ->
                        copied = n
                        check(!store.installed(model))
                    }
                }
            }
            check(copied == model.bytes && !store.installed(model) && !store.file(model).exists())
            check(store.file(model).parentFile!!.listFiles().orEmpty().none { it.name.endsWith(".part") })
            // The downloader generated a key with the same alias in its own UID. Edge can still
            // decrypt its original synthetic challenge; neither key was exportable.
            val local = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }.getKey(alias, null) as SecretKey
            val bytes = sentinel.readBytes()
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, local, GCMParameterSpec(128, bytes, 0, 12))
            check(cipher.doFinal(bytes, 12, bytes.size - 12).contentEquals(challenge))
            openLockedVault()
            // Include a quiet tail so immediate callbacks after the local work are sampled too.
            SystemClock.sleep(2_000)
            val after = ownTraffic()
            val rx = after.first - before.first
            val tx = after.second - before.second
            if (rx < 0 || tx < 0) {
                reportMeter("NONMONOTONIC")
                throw AssertionError("Edge UID counters decreased during measurement")
            }
            reportMeter("rx_bytes=$rx tx_bytes=$tx elapsed_ms=${SystemClock.elapsedRealtime() - started}")
            check(rx == 0L && tx == 0L)
        } finally {
            request.delete()
            File(rendezvous, "unoffered-checked").delete()
            File(rendezvous, "available").delete()
        }
    }

    @Test fun localModelVerificationAndVaultWithoutDownloader() {
        check(context.packageName == edge)
        val missing = try { context.packageManager.getApplicationInfo(downloader, 0); false }
            catch (_: PackageManager.NameNotFoundException) { true }
        check(missing && !ModelProtocol.sameSigner(context, downloader))
        rejected { ModelHandoff(context).begin(artifact) }
        val store = ModelStore(File(context.noBackupFilesDir, "boundary-models"))
        val content = ByteArray(80_000) { (it % 251).toByte() }
        val digest = MessageDigest.getInstance("SHA-256").digest(content).joinToString("") { "%02x".format(it) }
        val fixture = ModelStore.Model("Synthetic", "fixture.litertlm", content.size.toLong(), digest)
        val wrong = content.copyOf().also { it[it.lastIndex] = 0 }
        check(!wrong.contentEquals(content))
        rejected { store.install(fixture, ByteArrayInputStream(wrong), { false }, {}) }
        check(!store.file(fixture).exists())
        var sampled = 0
        store.install(fixture, ByteArrayInputStream(content), { false }) {
            check(!store.installed(fixture))
            sampled++
        }
        check(sampled > 0 && store.installed(fixture))
        store.verifyInstalled(fixture)
        rejected { store.install(fixture, ByteArrayInputStream(wrong), { false }, {}) }
        check(store.file(fixture).readBytes().contentEquals(content))
        openLockedVault()
    }

    private fun ownTraffic(): Pair<Long, Long> {
        val uid = Process.myUid()
        val rx = TrafficStats.getUidRxBytes(uid)
        val tx = TrafficStats.getUidTxBytes(uid)
        if (rx < 0 || tx < 0) {
            reportMeter("UNSUPPORTED")
            throw AssertionError("Android did not provide Edge's own UID counters")
        }
        return rx to tx
    }

    private fun reportMeter(value: String) {
        instrumentation.sendStatus(2, Bundle().apply { putString("edge_meter", value) })
    }

    private fun openLockedVault() {
        val app = context.applicationContext as EdgeApplication
        val activity = instrumentation.startActivitySync(Intent(context, EdgeActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) as EdgeActivity
        try {
            await("local vault startup", 15_000) {
                app.vault.state.value.phase in listOf(VaultPhase.NEW, VaultPhase.LOCKED)
            }
            check(!app.vault.unlocked.value && app.vault.state.value.original == null && app.vault.state.value.draft.body.isEmpty())
        } finally { instrumentation.runOnMainSync { activity.finishAndRemoveTask() } }
    }

    private fun response(nonce: String): Intent = ModelProtocol.envelope(ModelProtocol.HANDOFF, artifact, nonce)
        .setData(ModelProtocol.handoffUri(downloader, artifact, nonce)).addFlags(read)

    private fun granted(uri: Uri, flags: Int) =
        context.checkUriPermission(uri, Process.myPid(), Process.myUid(), flags) == PackageManager.PERMISSION_GRANTED

    private fun rejected(action: () -> Unit) {
        try { action() } catch (_: IOException) { return }
        throw AssertionError("Expected model operation to reject the input")
    }

    private fun await(name: String, timeout: Long, predicate: () -> Boolean) {
        val end = SystemClock.elapsedRealtime() + timeout
        do {
            if (predicate()) return
            SystemClock.sleep(100)
        } while (SystemClock.elapsedRealtime() < end)
        throw AssertionError("Timed out waiting for $name")
    }
}
