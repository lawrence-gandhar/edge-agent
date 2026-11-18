package com.personal.edgeagent.core.platform

import android.os.Build
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyInfo
import android.security.keystore.KeyProperties
import com.personal.edgeagent.core.security.SecretKeyProvider
import java.security.KeyStore
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory

/** Where the key material lives. Emulators are software-backed; a physical phone should report hardware. */
enum class KeyProtection { HARDWARE, SOFTWARE, UNKNOWN }

/**
 * The AES key behind [com.personal.edgeagent.core.security.FieldCipher], held in the Android Keystore. The key is
 * created on first use, is not exportable, and is excluded from backups with the rest of the app data.
 */
class KeystoreSecretKeyProvider(private val alias: String = DEFAULT_ALIAS) : SecretKeyProvider {
    // The handle is a reference into the Keystore, not the key bytes; reloading it for every field is needlessly slow.
    @Volatile
    private var cached: SecretKey? = null

    @Synchronized
    override fun key(): SecretKey = cached ?: load().also { cached = it }

    private fun load(): SecretKey {
        val store = KeyStore.getInstance(PROVIDER).apply { load(null) }
        return (store.getKey(alias, null) as? SecretKey) ?: generate()
    }

    /** Reports hardware backing without ever exposing the key. */
    fun protection(): KeyProtection = try {
        val info = SecretKeyFactory.getInstance(key().algorithm, PROVIDER).getKeySpec(key(), KeyInfo::class.java)
        if (isHardware(info as KeyInfo)) KeyProtection.HARDWARE else KeyProtection.SOFTWARE
    } catch (_: java.security.GeneralSecurityException) {
        KeyProtection.UNKNOWN
    }

    private fun isHardware(info: KeyInfo): Boolean = if (Sdk.atLeast(Build.VERSION_CODES.S)) {
        info.securityLevel != KeyProperties.SECURITY_LEVEL_SOFTWARE
    } else {
        @Suppress("DEPRECATION") // Replaced by securityLevel on API 31; this branch only runs below it.
        info.isInsideSecureHardware
    }

    private fun generate(): SecretKey {
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(KEY_BITS)
            .build()
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, PROVIDER)
        generator.init(spec)
        return generator.generateKey()
    }

    private companion object {
        const val PROVIDER = "AndroidKeyStore"
        const val DEFAULT_ALIAS = "edge_agent_field_key_v1"
        const val KEY_BITS = 256
    }
}
