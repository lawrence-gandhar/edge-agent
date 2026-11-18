package com.personal.edgeagent.core.security

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.failure
import java.security.GeneralSecurityException
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * The one way sensitive values are encrypted before they are persisted (ADR-007). [context] is authenticated but
 * not stored, so a ciphertext copied into another row or column fails to decrypt.
 */
interface FieldCipher {
    fun encrypt(plain: String, context: String): AppResult<String>
    fun decrypt(token: String, context: String): AppResult<String>
}

/** Supplies the AES key. On Android it is an Android Keystore key that never leaves secure hardware or the TEE. */
fun interface SecretKeyProvider {
    fun key(): SecretKey
}

/** AES-256-GCM. Token format: `v1:` + URL-safe Base64 of (12-byte IV + ciphertext + 16-byte tag). */
class AesGcmFieldCipher(private val keys: SecretKeyProvider) : FieldCipher {
    override fun encrypt(plain: String, context: String): AppResult<String> = guarded("Encryption failed") {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        // The provider generates the IV: Android Keystore keys refuse caller-supplied IVs.
        cipher.init(Cipher.ENCRYPT_MODE, keys.key())
        cipher.updateAAD(context.toByteArray(Charsets.UTF_8))
        val sealed = cipher.iv + cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        VERSION_PREFIX + Base64.getUrlEncoder().withoutPadding().encodeToString(sealed)
    }

    override fun decrypt(token: String, context: String): AppResult<String> {
        if (!token.startsWith(VERSION_PREFIX)) return failure(AppError.InvalidArgument("Unknown encryption format"))
        return guarded("Encrypted data cannot be read (wrong key or altered data)") {
            val sealed = Base64.getUrlDecoder().decode(token.removePrefix(VERSION_PREFIX))
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.DECRYPT_MODE, keys.key(), GCMParameterSpec(TAG_BITS, sealed.copyOfRange(0, IV_BYTES)))
            cipher.updateAAD(context.toByteArray(Charsets.UTF_8))
            String(cipher.doFinal(sealed, IV_BYTES, sealed.size - IV_BYTES), Charsets.UTF_8)
        }
    }

    private fun guarded(message: String, block: () -> String): AppResult<String> = try {
        AppResult.Success(block())
    } catch (_: GeneralSecurityException) {
        failure(AppError.Unavailable(message))
    } catch (_: IllegalArgumentException) {
        failure(AppError.Unavailable(message))
    } catch (_: IndexOutOfBoundsException) {
        failure(AppError.Unavailable(message))
    }

    private companion object {
        const val TRANSFORMATION = "AES/GCM/NoPadding"
        const val VERSION_PREFIX = "v1:"
        const val IV_BYTES = 12
        const val TAG_BITS = 128
    }
}
