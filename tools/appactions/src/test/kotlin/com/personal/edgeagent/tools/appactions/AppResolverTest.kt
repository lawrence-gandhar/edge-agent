package com.personal.edgeagent.tools.appactions

import com.personal.edgeagent.core.common.AppError
import com.personal.edgeagent.core.common.errorOrNull
import com.personal.edgeagent.core.common.getOrNull
import com.personal.edgeagent.domain.tools.LaunchableApp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AppResolverTest {
    private val resolver = AppResolver()
    private val apps = listOf(
        LaunchableApp("Settings", "com.android.settings"),
        LaunchableApp("Chrome", "com.android.chrome"),
        LaunchableApp("Clock", "com.google.android.deskclock"),
        LaunchableApp("Google Clock Widget", "com.example.widget"),
        LaunchableApp("Camera", "com.android.camera"),
        LaunchableApp("Camera Pro", "com.pro.camera"),
    )

    @Test
    fun exactPackageWins() {
        assertEquals("Chrome", resolver.resolve("com.android.chrome", apps).getOrNull()?.label)
        assertEquals("Chrome", resolver.resolve("COM.ANDROID.CHROME", apps).getOrNull()?.label)
    }

    @Test
    fun exactNameBeatsPartialNames() {
        assertEquals("com.android.camera", resolver.resolve("camera", apps).getOrNull()?.packageName)
    }

    @Test
    fun uniquePartialNameResolves() {
        assertEquals("Settings", resolver.resolve("sett", apps).getOrNull()?.label)
    }

    @Test
    fun severalPartialMatchesAreAmbiguousAndListCandidates() {
        // "oc" is inside both "Clock" and "Google Clock Widget", and is neither an exact name nor an exact package.
        val ambiguous = resolver.resolve("oc", apps).errorOrNull()
        assertTrue(ambiguous is AppError.InvalidArgument)
        assertTrue(ambiguous!!.message.contains("Clock"))
        assertTrue(ambiguous.message.contains("Google Clock Widget"))
        // An exact name still wins over the partial matches it is part of.
        assertEquals("com.google.android.deskclock", resolver.resolve("Clock", apps).getOrNull()?.packageName)
    }

    @Test
    fun unknownAppIsUnavailableAndBlankIsInvalid() {
        assertTrue(resolver.resolve("nothing", apps).errorOrNull() is AppError.Unavailable)
        assertTrue(resolver.resolve("  ", apps).errorOrNull() is AppError.InvalidArgument)
    }
}
