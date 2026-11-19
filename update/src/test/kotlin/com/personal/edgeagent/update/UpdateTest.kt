package com.personal.edgeagent.update

import com.personal.edgeagent.core.common.AppResult
import com.personal.edgeagent.core.testing.FakeSettingsRepository
import com.personal.edgeagent.domain.AppSettings
import com.personal.edgeagent.domain.update.UpdateOffer
import com.personal.edgeagent.domain.update.UpdateSettings
import com.personal.edgeagent.domain.update.UpdateState
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.emptyFlow
import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

private const val APK_TEXT = "pretend this is an apk"

class UpdateTest {
    private lateinit var server: MockWebServer
    private lateinit var cache: File
    private val apk = APK_TEXT.toByteArray()
    private val sha = Files.createTempFile("a", ".apk").toFile().also { it.writeBytes(apk) }.let(ApkChecks::sha256)

    @Before
    fun start() {
        server = MockWebServer().also { it.start() }
        cache = Files.createTempDirectory("updates").toFile()
    }

    @After
    fun stop() = server.close()

    private fun address() = server.url("/").toString().trimEnd('/')

    private fun manifest(code: Long = 20, size: Int = apk.size, checksum: String = sha) =
        """{"versionCode":$code,"versionName":"1.0.$code","apk":"app.apk","sizeBytes":$size,"sha256":"$checksum","notes":"n"}"""

    private fun reply(body: String) = MockResponse.Builder().code(200).body(body).build()

    private class FakeInstaller(var allowed: Boolean = true) : ApkInstaller {
        val installed = mutableListOf<Long>()
        override fun canInstall() = allowed
        override suspend fun install(file: File): AppResult<Unit> {
            installed += file.length()
            return AppResult.Success(Unit)
        }
    }

    private fun updater(
        settings: UpdateSettings,
        installer: FakeInstaller = FakeInstaller(),
        inspector: ArchiveInspector = ArchiveInspector { _, _ -> null },
    ) = DefaultAppUpdater(
        FakeSettingsRepository(AppSettings(update = settings)), UpdateHttp(), InstalledVersion(10, "1.0.10"), cache,
        inspector, installer, CoroutineScope(Dispatchers.Unconfined), emptyFlow(),
    )

    private fun agreed(url: String = address()) =
        UpdateSettings(url = url, consentedTo = com.personal.edgeagent.domain.inference.hostOf(url))

    @Test
    fun `a good manifest is read and a bad one is refused with a reason`() {
        val offer = (VersionManifest.parse(manifest()) as AppResult.Success).value
        assertEquals("1.0.20", offer.versionName)
        listOf(
            "not json", """{"versionCode":1}""", manifest(checksum = "zz"),
            manifest().replace("app.apk", "../evil.apk"), manifest().replace("app.apk", "https://x/app.apk"),
        ).forEach { assertTrue(it, VersionManifest.parse(it) is AppResult.Failure) }
    }

    @Test
    fun `nothing is requested without an address, an agreement or an acceptable address`() = runBlocking {
        listOf(
            UpdateSettings(),
            UpdateSettings(url = address()),
            agreed("http://example.com"),
        ).forEach { assertTrue(updater(it).check() is UpdateState.CheckFailed) }
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `a newer release is offered and the same or an older one is not`() = runBlocking {
        server.enqueue(reply(manifest(code = 20)))
        assertTrue(updater(agreed()).check() is UpdateState.Available)
        server.enqueue(reply(manifest(code = 10)))
        assertEquals(UpdateState.UpToDate, updater(agreed()).check())
    }

    @Test
    fun `a redirect and a missing file are refused`() = runBlocking {
        server.enqueue(MockResponse.Builder().code(302).addHeader("Location", "http://elsewhere/").build())
        assertTrue((updater(agreed()).check() as UpdateState.CheckFailed).reason.contains("redirect"))
        server.enqueue(MockResponse.Builder().code(404).build())
        assertTrue(updater(agreed()).check() is UpdateState.CheckFailed)
    }

    @Test
    fun `a verified download is handed to the installer and the cached file is removed`() = runBlocking {
        val installer = FakeInstaller()
        val offer = (VersionManifest.parse(manifest()) as AppResult.Success).value
        server.enqueue(reply(APK_TEXT))
        updater(agreed(), installer).install(offer)
        assertEquals(listOf(apk.size.toLong()), installer.installed)
        assertEquals(0, cache.listFiles().orEmpty().size)
    }

    @Test
    fun `a wrong checksum, a wrong size or a rejected signature never reaches the installer`() = runBlocking {
        val installer = FakeInstaller()
        val cases = listOf(
            manifest(checksum = "0".repeat(64)) to ArchiveInspector { _, _ -> null },
            manifest(size = 5) to ArchiveInspector { _, _ -> null },
            manifest() to ArchiveInspector { _, _ -> "signed with a different key" },
        )
        cases.forEach { (text, inspector) ->
            val offer = (VersionManifest.parse(text) as AppResult.Success).value
            server.enqueue(reply(APK_TEXT))
            val updater = updater(agreed(), installer, inspector)
            updater.install(offer)
            assertTrue(text, updater.state.value is UpdateState.InstallFailed)
        }
        assertTrue(installer.installed.isEmpty())
        assertEquals(0, cache.listFiles().orEmpty().size)
    }

    @Test
    fun `without permission to install apps the person is asked first and nothing is downloaded`() = runBlocking {
        val offer = (VersionManifest.parse(manifest()) as AppResult.Success).value
        val updater = updater(agreed(), FakeInstaller(allowed = false))
        updater.install(offer)
        assertTrue(updater.state.value is UpdateState.NeedsInstallPermission)
        assertEquals(0, server.requestCount)
    }

    @Test
    fun `an agreement for one host does not cover another and a release is announced once`() {
        val settings = agreed("https://one.example")
        assertTrue(settings.isConsented)
        assertFalse(settings.copy(url = "https://two.example").isConsented)
        val offer = UpdateOffer(20, "1.0.20", "a.apk", 1, sha)
        assertTrue(settings.shouldAnnounce(offer))
        assertFalse(settings.copy(notifiedVersionCode = 20).shouldAnnounce(offer))
        assertFalse(settings.copy(skippedVersionCode = 20).shouldAnnounce(offer))
        assertTrue(settings.copy(skippedVersionCode = 20).shouldAnnounce(offer.copy(versionCode = 21)))
        assertNull(settings.addressProblem)
        assertNotNull(settings.copy(url = "http://example.com").addressProblem)
    }
}
