package com.personal.edgeagent.core.security

import org.junit.Assert.assertEquals
import org.junit.Test

class SensitiveActionLexiconTest {
    private fun classify(label: String?) = SensitiveActionLexicon.classify(label)

    @Test
    fun harmlessLabelsAreNone() {
        listOf("Network & internet", "Search settings", "Back", "", null, "Sender info").forEach {
            assertEquals("label: $it", Sensitivity.NONE, classify(it))
        }
    }

    @Test
    fun sendDeleteSubmitAreSensitive() {
        listOf("Send", "SEND message", "Delete all", "Submit form", "Remove item", "Reset settings").forEach {
            assertEquals("label: $it", Sensitivity.SENSITIVE, classify(it))
        }
    }

    @Test
    fun moneyAndAccountSecurityAreCritical() {
        listOf(
            "Pay now", "Transfer funds", "Buy", "Purchase", "Place order", "Change password", "Delete account",
            "Payment methods", "Checkout",
        ).forEach { assertEquals("label: $it", Sensitivity.CRITICAL, classify(it)) }
    }

    @Test
    fun criticalWinsWhenBothAppear() {
        assertEquals(Sensitivity.CRITICAL, classify("Delete account and send"))
    }

    @Test
    fun matchingIsWholeWordNotSubstring() {
        assertEquals(Sensitivity.NONE, classify("Resend later"))
        assertEquals(Sensitivity.NONE, classify("Paying attention"))
    }

    @Test
    fun matchingIgnoresPunctuationAndCase() {
        assertEquals(Sensitivity.SENSITIVE, classify("(send)"))
        assertEquals(Sensitivity.CRITICAL, classify("PAY!"))
    }
}
