package com.personal.edgeagent.domain.inference

import com.personal.edgeagent.domain.AppSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InferenceModeTest {
    @Test
    fun `local is the default and nothing is consented`() {
        assertFalse(RemoteInferenceSettings().isConsented)
        assertEquals(InferenceMode.LOCAL, AppSettings().inferenceMode)
    }

    @Test
    fun `consent covers both addresses and a change asks again`() {
        val agreed = RemoteInferenceSettings().let { it.copy(consentedTo = it.consentKey) }
        assertTrue(agreed.isConsented)
        assertFalse(agreed.copy(baseUrl = "http://elsewhere:11434").isConsented)
        assertFalse(agreed.copy(speechBaseUrl = "http://elsewhere:8000").isConsented)
        assertTrue(agreed.copy(model = "other:model").isConsented)
    }

    @Test
    fun `host is read from an address`() {
        assertEquals("10.0.2.2:11434", hostOf("http://10.0.2.2:11434/api"))
        assertEquals("example.com", hostOf(" https://example.com "))
    }

    @Test
    fun `private http addresses are fine and public http is warned`() {
        assertNull(addressWarning("http://10.0.2.2:11434"))
        assertNull(addressWarning("http://192.168.1.20:11434"))
        assertNull(addressWarning("http://172.20.0.5:11434"))
        assertNull(addressWarning("http://localhost:11434"))
        assertNull(addressWarning("https://ai.example.com"))
        assertNotNull(addressWarning("http://203.0.113.9:11434"))
        assertNotNull(addressWarning("http://172.32.0.1:11434"))
        assertNotNull(addressWarning("ftp://host"))
        assertNotNull(addressWarning(""))
    }
}
