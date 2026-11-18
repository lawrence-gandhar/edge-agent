package com.personal.edgeagent.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.personal.edgeagent.core.testing.fakeVoiceAsset
import com.personal.edgeagent.domain.voice.VoiceAssetKind
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The real table: rows survive a round trip, sort by kind then name, update in place, and unknown kinds are skipped. */
@RunWith(AndroidJUnit4::class)
class VoiceAssetStoreTest {
    private lateinit var database: EdgeAgentDatabase
    private lateinit var store: RoomVoiceAssetStore

    @Before
    fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, EdgeAgentDatabase::class.java).build()
        store = RoomVoiceAssetStore(database.voiceAssetDao())
    }

    @After
    fun close() = database.close()

    @Test
    fun aStoredBundleComesBackUnchanged() = runBlocking {
        val asset = fakeVoiceAsset("a", VoiceAssetKind.TTS)
        store.upsert(asset)
        assertEquals(asset, store.find("a"))
        assertNull(store.find("other"))
    }

    @Test
    fun rowsAreSortedByKindThenNameAndUpsertReplaces() = runBlocking {
        store.upsert(fakeVoiceAsset("z", VoiceAssetKind.STT))
        store.upsert(fakeVoiceAsset("a", VoiceAssetKind.STT))
        store.upsert(fakeVoiceAsset("m", VoiceAssetKind.TTS))
        assertEquals(listOf("a", "z", "m"), store.observeAll().first().map { it.id })

        store.upsert(fakeVoiceAsset("a", VoiceAssetKind.STT).copy(version = "2"))
        assertEquals("2", store.find("a")?.version)
        assertEquals(3, store.observeAll().first().size)
    }

    @Test
    fun deleteRemovesTheRow() = runBlocking {
        store.upsert(fakeVoiceAsset("a"))
        store.delete("a")
        assertTrue(store.observeAll().first().isEmpty())
    }

    @Test
    fun aRowWithAKindFromANewerAppIsSkippedNotShownWrongly() = runBlocking {
        database.voiceAssetDao().upsert(
            VoiceAssetEntity("x", "Future", "SPEAKER_ID", "en", "1", "MIT", "/p", 1, "h"),
        )
        store.upsert(fakeVoiceAsset("a"))
        assertEquals(listOf("a"), store.observeAll().first().map { it.id })
        assertNull(store.find("x"))
    }
}
