package com.personal.edgeagent.core.database

import android.content.Context
import androidx.room.Room

/** Builds the production database so callers do not need a Room dependency. */
fun createDatabase(context: Context): EdgeAgentDatabase =
    Room.databaseBuilder(context, EdgeAgentDatabase::class.java, EdgeAgentDatabase.NAME).build()
