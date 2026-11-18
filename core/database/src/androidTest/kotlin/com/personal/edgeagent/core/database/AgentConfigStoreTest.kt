package com.personal.edgeagent.core.database

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.personal.edgeagent.domain.agent.AgentConfig
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/** Agent settings survive a round trip through the real table, including the "no tools narrowed" null. */
@RunWith(AndroidJUnit4::class)
class AgentConfigStoreTest {
    private lateinit var database: EdgeAgentDatabase
    private lateinit var store: RoomAgentConfigStore

    @Before
    fun open() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        database = Room.inMemoryDatabaseBuilder(context, EdgeAgentDatabase::class.java).build()
        store = RoomAgentConfigStore(database.agentConfigDao())
    }

    @After
    fun close() = database.close()

    @Test
    fun aSavedConfigComesBackExactly() = runBlocking {
        val config = AgentConfig("device", false, "Be brief.", setOf("device.status", "volume.set"), 3, "native")
        store.save(config)
        assertEquals(listOf(config), store.observeAll().first())
    }

    @Test
    fun savingAgainReplacesTheRowAndNullToolsStayNull() = runBlocking {
        store.save(AgentConfig("apps", true, toolNames = setOf("app.open")))
        store.save(AgentConfig("apps", true, toolNames = null))
        val rows = store.observeAll().first()
        assertEquals(1, rows.size)
        assertNull(rows.single().toolNames)
    }

    @Test
    fun anEmptyNarrowingIsKeptDistinctFromNoNarrowing() = runBlocking {
        store.save(AgentConfig("apps", true, toolNames = emptySet()))
        assertEquals(emptySet<String>(), store.observeAll().first().single().toolNames)
    }
}
