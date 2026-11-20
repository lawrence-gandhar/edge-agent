package com.personal.edgeagent.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.personal.edgeagent.core.testing.BrokenFieldCipher
import com.personal.edgeagent.core.testing.testFieldCipher
import com.personal.edgeagent.domain.telecom.CallScript
import com.personal.edgeagent.domain.telecom.CallTranscript
import com.personal.edgeagent.domain.telecom.TranscriptTurn
import com.personal.edgeagent.domain.telecom.TurnSpeaker
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** The real tables behind the call assistant: scripts and transcripts round-trip, and their words are sealed. */
@RunWith(AndroidJUnit4::class)
class CallStoresTest {
    private lateinit var database: EdgeAgentDatabase
    private lateinit var scripts: RoomScriptStore
    private lateinit var transcripts: RoomTranscriptStore

    @Before
    fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, EdgeAgentDatabase::class.java).build()
        scripts = RoomScriptStore(database.callScriptDao(), testFieldCipher())
        transcripts = RoomTranscriptStore(database.callTranscriptDao(), testFieldCipher())
    }

    @After
    fun close() = database.close()

    @Test
    fun seedingAddsTheTwoDefaultScriptsOnceAndNeverOverwritesEdits() = runBlocking {
        scripts.seedDefaults()
        assertEquals(listOf("Busy", "Call you later"), scripts.scripts.first().map { it.name })
        val busy = checkNotNull(scripts.findByName("busy"))
        scripts.save(busy.copy(text = "Edited"))
        scripts.seedDefaults()
        assertEquals("Edited", scripts.findByName("BUSY")?.text)
    }

    @Test
    fun aScriptsWordsAreStoredSealedAndComeBackUnchanged() = runBlocking {
        scripts.save(CallScript("s1", "Gate", "Leave it at the gate.", useModel = true, prompt = "polite"))
        val row = checkNotNull(database.callScriptDao().findByName("Gate"))
        assertFalse("Leave it at the gate." in row.encryptedText)
        assertEquals(CallScript("s1", "Gate", "Leave it at the gate.", true, "polite"), scripts.findByName("Gate"))
        scripts.delete("s1")
        assertNull(scripts.findByName("Gate"))
    }

    @Test
    fun aTranscriptRoundTripsAsSealedTextAndCanBeDeleted() = runBlocking {
        val call = CallTranscript(
            "call-1", "5551234", 10,
            listOf(TranscriptTurn(TurnSpeaker.ASSISTANT, "I am busy.", 11), TranscriptTurn(TurnSpeaker.OTHER, "ok", 12)),
        )
        transcripts.save(call)
        val row = database.callTranscriptDao().observeAll().first().single()
        assertFalse("I am busy." in row.encryptedBody || "5551234" in row.encryptedBody)
        assertEquals(listOf(call), transcripts.transcripts.first())
        transcripts.save(call.copy(id = "call-2", startedAtMillis = 20))
        assertEquals(listOf("call-2", "call-1"), transcripts.transcripts.first().map { it.id })
        transcripts.delete("call-1")
        assertEquals(listOf("call-2"), transcripts.transcripts.first().map { it.id })
        transcripts.deleteAll()
        assertTrue(transcripts.transcripts.first().isEmpty())
    }

    @Test
    fun withTheKeyLostNothingIsWrittenAndNothingIsShownWrongly() = runBlocking {
        val broken = RoomScriptStore(database.callScriptDao(), BrokenFieldCipher())
        broken.save(CallScript("s", "X", "words"))
        assertTrue(database.callScriptDao().observeAll().first().isEmpty())
        scripts.save(CallScript("s2", "Y", "words"))
        assertTrue("an unreadable script is hidden", broken.scripts.first().isEmpty())
        assertNotNull(scripts.findByName("Y"))
    }
}
