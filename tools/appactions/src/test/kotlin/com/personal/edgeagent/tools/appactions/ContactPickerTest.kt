package com.personal.edgeagent.tools.appactions

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.errorOrNull
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.tools.ContactNumber
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ContactPickerTest {
    private fun c(name: String, number: String) = ContactNumber(name, number)

    @Test
    fun oneContactGivesItsFirstNumber() {
        val found = listOf(c("Harish Kumar", "111"), c("Harish Kumar", "222"))
        assertEquals("111", ContactPicker.pick("harish", found).getOrNull())
    }

    @Test
    fun anExactNameWinsOverOtherPartialMatches() {
        val found = listOf(c("Harish", "111"), c("Harish Kumar", "222"))
        assertEquals("111", ContactPicker.pick("harish", found).getOrNull())
    }

    @Test
    fun severalDifferentContactsAreAmbiguousAndNamed() {
        val error = ContactPicker.pick("raj", listOf(c("Raj A", "1"), c("Raj B", "2"))).errorOrNull()
        assertTrue(error is AppError.InvalidArgument)
        assertTrue(error!!.message.contains("Raj A"))
    }

    @Test
    fun noMatchIsReportedPlainly() {
        assertTrue(ContactPicker.pick("zed", emptyList()).errorOrNull() is AppError.Unavailable)
    }
}
