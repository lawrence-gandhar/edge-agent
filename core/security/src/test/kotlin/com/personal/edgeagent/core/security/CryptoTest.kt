package com.personal.edgeagent.core.security

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.core.testing.testFieldCipher
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.crypto.spec.SecretKeySpec

class CryptoTest {
    private val cipher = testFieldCipher()

    @Test
    fun encryptedValuesRoundTrip() {
        val token = cipher.encrypt("On my way, éè", "ctx").getOrNull()!!
        assertEquals("On my way, éè", cipher.decrypt(token, "ctx").getOrNull())
    }

    @Test
    fun theTokenDoesNotContainThePlaintextAndIsVersioned() {
        val token = cipher.encrypt("secret-reply", "ctx").getOrNull()!!
        assertTrue(token.startsWith("v1:"))
        assertTrue("secret-reply" !in token)
    }

    @Test
    fun everyEncryptionUsesAFreshIv() {
        val first = cipher.encrypt("same", "ctx").getOrNull()
        val second = cipher.encrypt("same", "ctx").getOrNull()
        assertNotEquals(first, second)
    }

    @Test
    fun aDifferentContextFailsToDecrypt() {
        val token = cipher.encrypt("x", "row-1").getOrNull()!!
        assertTrue(cipher.decrypt(token, "row-2") is AppResult.Failure)
    }

    @Test
    fun anAlteredTokenFailsToDecrypt() {
        val token = cipher.encrypt("x", "ctx").getOrNull()!!
        val flipped = token.dropLast(1) + if (token.last() == 'A') 'B' else 'A'
        assertTrue(cipher.decrypt(flipped, "ctx") is AppResult.Failure)
    }

    @Test
    fun aDifferentKeyFailsToDecrypt() {
        val token = cipher.encrypt("x", "ctx").getOrNull()!!
        val other = AesGcmFieldCipher { SecretKeySpec(ByteArray(32) { 7 }, "AES") }
        assertTrue(other.decrypt(token, "ctx") is AppResult.Failure)
    }

    @Test
    fun garbageAndUnknownVersionsFailInsteadOfThrowing() {
        assertTrue(cipher.decrypt("plain text", "ctx") is AppResult.Failure)
        assertTrue(cipher.decrypt("v1:!!!", "ctx") is AppResult.Failure)
        assertTrue(cipher.decrypt("v1:", "ctx") is AppResult.Failure)
    }

    @Test
    fun canonicalJsonIgnoresKeyOrderAndNumberType() {
        val one = ArgsCanonicalizer.canonicalize(mapOf("b" to 1, "a" to "x"))
        val two = ArgsCanonicalizer.canonicalize(mapOf("a" to "x", "b" to 1.0))
        assertEquals(one, two)
        assertEquals("{\"a\":\"x\",\"b\":1}", one)
    }

    @Test
    fun canonicalJsonSortsNestedMapsAndKeepsListOrder() {
        val canonical = ArgsCanonicalizer.canonicalize(mapOf("m" to mapOf("z" to 1, "a" to listOf(2, 1))))
        assertEquals("{\"m\":{\"a\":[2,1],\"z\":1}}", canonical)
    }

    @Test
    fun theDigestBindsToolNameAndArguments() {
        val base = ArgsDigester.digest("notifications.reply", mapOf("key" to "k", "text" to "hi"))
        assertEquals(64, base.length)
        assertEquals(base, ArgsDigester.digest("notifications.reply", mapOf("text" to "hi", "key" to "k")))
        assertNotEquals(base, ArgsDigester.digest("notifications.reply", mapOf("key" to "k", "text" to "hi!")))
        assertNotEquals(base, ArgsDigester.digest("notifications.dismiss", mapOf("key" to "k", "text" to "hi")))
    }
}
