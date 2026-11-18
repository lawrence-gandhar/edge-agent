package com.personal.edgeagent.core.database

import com.personal.edgeagent.core.common.LogEntry
import com.personal.edgeagent.core.common.LogHistory
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class RoomLogHistory(private val dao: LogDao) : LogHistory {
    override fun observeRecent(limit: Int): Flow<List<LogEntry>> =
        dao.observeRecent(limit).map { rows -> rows.map { it.toDomain() } }
}
