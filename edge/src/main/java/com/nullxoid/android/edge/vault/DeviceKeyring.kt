package com.nullxoid.android.edge.vault

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import java.nio.ByteBuffer
import java.security.GeneralSecurityException
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/** The small local wrapper contains a version, a key identifier, an IV and a GCM ciphertext. */
class DeviceKeyring {
    private val store get() = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }

    fun wrapNew(master: ByteArray): ByteArray {
        require(master.size == 32)
        val pending = prepareWrap()
        try { return pending.seal(master) } catch (e: Exception) { pending.discard(); throw e }
    }

    /** Starts the Keystore operation while the fresh device authentication token is valid. */
    internal fun prepareWrap(): PendingWrap {
        val id = UUID.randomUUID()
        val name = PREFIX + id
        val spec = KeyGenParameterSpec.Builder(
            name, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setKeySize(256)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setRandomizedEncryptionRequired(true)
            .setUserAuthenticationRequired(true)
            .setUserAuthenticationParameters(
                60, KeyProperties.AUTH_BIOMETRIC_STRONG or KeyProperties.AUTH_DEVICE_CREDENTIAL
            )
            .setUnlockedDeviceRequired(true)
            .build()
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(spec)
        val key = generator.generateKey()
        try {
            val header = ByteBuffer.allocate(HEADER).put(VERSION).putLong(id.mostSignificantBits)
                .putLong(id.leastSignificantBits).array()
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key)
            check(cipher.iv.size == IV)
            cipher.updateAAD(header)
            return PendingWrap(header, cipher) { store.deleteEntry(name) }
        } catch (e: Exception) {
            store.deleteEntry(name)
            throw e
        }
    }

    internal class PendingWrap(private val header: ByteArray, private val cipher: Cipher, val discard: () -> Unit) {
        private var used = false
        fun seal(master: ByteArray): ByteArray {
            check(!used)
            require(master.size == 32)
            used = true
            return header + cipher.iv + cipher.doFinal(master)
        }
    }

    fun unwrap(wrapped: ByteArray): ByteArray {
        val key = store.getKey(alias(wrapped), null) as? SecretKey
            ?: throw GeneralSecurityException("Device key unavailable")
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, wrapped, HEADER, IV))
        cipher.updateAAD(wrapped, 0, HEADER)
        return cipher.doFinal(wrapped, HEADER + IV, 48)
    }

    fun alias(wrapped: ByteArray): String {
        require(wrapped.size == HEADER + IV + 48 && wrapped[0] == VERSION) { "Invalid local wrapper" }
        val buffer = ByteBuffer.wrap(wrapped)
        buffer.get()
        return PREFIX + UUID(buffer.long, buffer.long)
    }

    /** Only call after a committed replacement, or for a newly created wrapper that was never installed. */
    fun retire(wrapped: ByteArray) { store.deleteEntry(alias(wrapped)) }

    private companion object {
        const val PREFIX = "nullxoid.edge.vault."
        const val VERSION: Byte = 1
        const val HEADER = 17
        const val IV = 12
        const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
