package com.example.proton

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import uniffi.mail_uniffi.OsKeyChain
import uniffi.mail_uniffi.OsKeyChainEntryKind
import uniffi.mail_uniffi.OsKeyChainException
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Hardware-backed Android KeyStore AES-256-GCM implementation of Proton's [OsKeyChain].
 * Encrypts Rust core session & device keys at rest inside private app storage.
 */
class EncryptedProtonKeyChain(
    context: Context
) : OsKeyChain {

    private val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val lock = Any()

    override fun store(kind: OsKeyChainEntryKind, key: String) {
        synchronized(lock) {
            try {
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
                val iv = cipher.iv
                val encrypted = cipher.doFinal(key.toByteArray(Charsets.UTF_8))
                val payload = ByteArray(1 + iv.size + encrypted.size)
                payload[0] = iv.size.toByte()
                System.arraycopy(iv, 0, payload, 1, iv.size)
                System.arraycopy(encrypted, 0, payload, 1 + iv.size, encrypted.size)
                val encoded = Base64.encodeToString(payload, Base64.NO_WRAP)
                if (!prefs.edit().putString(kind.name, encoded).commit()) {
                    throw IllegalStateException("Failed to commit encrypted keychain entry")
                }
            } catch (e: Exception) {
                throw OsKeyChainException.Os(e.message ?: "KeyChain store failure")
            }
        }
    }

    override fun load(kind: OsKeyChainEntryKind): String? {
        synchronized(lock) {
            try {
                val encoded = prefs.getString(kind.name, null) ?: return null
                val payload = Base64.decode(encoded, Base64.NO_WRAP)
                if (payload.isEmpty()) return null
                val ivLen = payload[0].toInt() and 0xFF
                if (payload.size <= 1 + ivLen) return null
                val iv = payload.copyOfRange(1, 1 + ivLen)
                val ciphertext = payload.copyOfRange(1 + ivLen, payload.size)
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(128, iv))
                val plain = cipher.doFinal(ciphertext)
                return String(plain, Charsets.UTF_8)
            } catch (e: Exception) {
                throw OsKeyChainException.Os(e.message ?: "KeyChain load failure")
            }
        }
    }

    override fun delete(kind: OsKeyChainEntryKind) {
        synchronized(lock) {
            try {
                if (!prefs.edit().remove(kind.name).commit()) {
                    throw IllegalStateException("Failed to delete keychain entry")
                }
            } catch (e: Exception) {
                throw OsKeyChainException.Os(e.message ?: "KeyChain delete failure")
            }
        }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    companion object {
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "tor_proton_mail_master_aes_key"
        private const val PREFS_NAME = "tor_proton_secure_keychain"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
    }
}
