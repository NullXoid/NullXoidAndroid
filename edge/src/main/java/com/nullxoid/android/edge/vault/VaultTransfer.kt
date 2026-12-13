package com.nullxoid.android.edge.vault

import android.content.Context
import android.net.Uri
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import java.io.Closeable
import java.io.File
import java.io.FilterInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException

/** One SAF operation. No persisted permission, plaintext import copy or plaintext export. */
internal class VaultTransfer {
    private val signal = CancellationSignal()
    @Volatile private var cancelled = false
    @Volatile private var stream: Closeable? = null

    fun cancel() {
        cancelled = true
        // A remote document provider can block even in a cancellation callback.
        Thread({
            runCatching { signal.cancel() }
            runCatching { stream?.close() }
        }, "Vault document cancel").apply { isDaemon = true; start() }
    }

    private fun checkActive(live: () -> Boolean) {
        if (cancelled || !live()) throw InterruptedIOException()
    }

    fun read(context: Context, uri: Uri, live: () -> Boolean, consume: (InputStream) -> Unit) {
        checkActive(live)
        val fd = context.contentResolver.openFileDescriptor(uri, "r", signal)
            ?: throw IOException("Backup source unavailable")
        ParcelFileDescriptor.AutoCloseInputStream(fd).use { source ->
            stream = source
            try {
                checkActive(live)
                if (fd.statSize > VaultArchive.MAX_ARCHIVE_BYTES) throw IOException("Backup too large")
                val guarded = object : FilterInputStream(source) {
                    override fun read(): Int { checkActive(live); return super.read() }
                    override fun read(b: ByteArray, off: Int, len: Int): Int {
                        checkActive(live)
                        return super.read(b, off, len)
                    }
                }
                consume(guarded)
            } finally { stream = null }
        }
    }

    fun write(context: Context, uri: Uri, encrypted: File, live: () -> Boolean) {
        checkActive(live)
        val size = encrypted.length()
        if (size !in 1..VaultArchive.MAX_ARCHIVE_BYTES) throw IOException("Invalid backup size")
        val fd = context.contentResolver.openFileDescriptor(uri, "wt", signal)
            ?: throw IOException("Backup destination unavailable")
        ParcelFileDescriptor.AutoCloseOutputStream(fd).use { dest ->
            stream = dest
            try {
                encrypted.inputStream().use { input ->
                    val block = ByteArray(64 * 1024)
                    var count = 0L
                    while (true) {
                        checkActive(live)
                        val n = input.read(block)
                        if (n < 0) break
                        dest.write(block, 0, n)
                        count += n
                    }
                    if (count != size) throw IOException("Incomplete backup")
                    dest.flush()
                }
                checkActive(live)
            } finally { stream = null }
        }
    }
}
