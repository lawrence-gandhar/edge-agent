package com.personal.edgeagent.tools.appactions

import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class ActionInputValidatorTest {
    @Test
    fun acceptsCommonPhoneFormats() {
        listOf("+15551234567", "555-123-4567", "(555) 123 4567", "0044 20 7946 0958", "112").forEach {
            assertNull("number: $it", ActionInputValidator.phoneNumber(it))
        }
    }

    @Test
    fun rejectsMalformedPhoneNumbers() {
        listOf(
            "", "abc", "12", "+", "555;rm", "123456789012345678901", "tel:555", "(((", "++15551234",
            "1234567890123456",
        ).forEach {
            assertNotNull("number: $it", ActionInputValidator.phoneNumber(it))
        }
    }

    @Test
    fun messageMustBeNonBlankAndBounded() {
        assertNull(ActionInputValidator.message("On my way"))
        assertNotNull(ActionInputValidator.message("   "))
        assertNotNull(ActionInputValidator.message("x".repeat(1_001)))
        assertNull(ActionInputValidator.message("x".repeat(1_000)))
    }

    @Test
    fun alarmBoundariesAreInclusive() {
        assertNull(ActionInputValidator.alarm(0, 0, ""))
        assertNull(ActionInputValidator.alarm(23, 59, "Wake up"))
        assertNotNull(ActionInputValidator.alarm(24, 0, ""))
        assertNotNull(ActionInputValidator.alarm(-1, 0, ""))
        assertNotNull(ActionInputValidator.alarm(7, 60, ""))
        assertNotNull(ActionInputValidator.alarm(7, 30, "x".repeat(101)))
    }

    @Test
    fun searchQueryMustBeNonBlankAndBounded() {
        assertNull(ActionInputValidator.searchQuery("weather"))
        assertNotNull(ActionInputValidator.searchQuery(""))
        assertNotNull(ActionInputValidator.searchQuery("q".repeat(501)))
    }
}
