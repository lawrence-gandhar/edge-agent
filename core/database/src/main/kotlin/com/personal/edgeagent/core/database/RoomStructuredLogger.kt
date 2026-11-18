package com.personal.edgeagent.core.database

import com.personal.edgeagent.core.common.LogEntry
import com.personal.edgeagent.core.common.StructuredLogger

class RoomStructuredLogger(private val dao: LogDao) : StructuredLogger {
    override suspend fun log(entry: LogEntry) {
        dao.insert(entry.toEntity())
    }
}
