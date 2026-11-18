package com.personal.edgeagent.di

import android.content.Context
import com.personal.edgeagent.approval.NotificationApprovalAnnouncer
import com.personal.edgeagent.privacy.AndroidPrivacyInspector
import com.personal.edgeagent.domain.privacy.PrivacyInspector
import com.personal.edgeagent.core.common.DispatcherProvider
import com.personal.edgeagent.core.common.IdGenerator
import com.personal.edgeagent.core.common.TimeProvider
import com.personal.edgeagent.core.database.ApprovalDao
import com.personal.edgeagent.core.database.AuditDao
import com.personal.edgeagent.core.database.EdgeAgentDatabase
import com.personal.edgeagent.core.database.RoomApprovalStore
import com.personal.edgeagent.core.database.RoomAuditStore
import com.personal.edgeagent.core.database.RoomToolJournal
import com.personal.edgeagent.core.database.ToolJournalDao
import com.personal.edgeagent.core.platform.KeystoreSecretKeyProvider
import com.personal.edgeagent.core.security.AesGcmFieldCipher
import com.personal.edgeagent.core.security.ApprovalManager
import com.personal.edgeagent.core.security.ApprovalSealer
import com.personal.edgeagent.core.security.FieldCipher
import com.personal.edgeagent.domain.security.ApprovalAnnouncer
import com.personal.edgeagent.domain.security.ApprovalRequester
import com.personal.edgeagent.domain.security.ApprovalResolver
import com.personal.edgeagent.domain.security.AuditHistory
import com.personal.edgeagent.domain.security.AuditStore
import com.personal.edgeagent.domain.security.ToolJournal
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

/** The security tables' DAOs. */
@Module
@InstallIn(SingletonComponent::class)
object SecurityDaoModule {
    @Provides
    fun approvalDao(database: EdgeAgentDatabase): ApprovalDao = database.approvalDao()

    @Provides
    fun auditDao(database: EdgeAgentDatabase): AuditDao = database.auditDao()

    @Provides
    fun toolJournalDao(database: EdgeAgentDatabase): ToolJournalDao = database.toolJournalDao()
}

/** Encryption, approvals, audit and the tool journal. One [ApprovalManager] serves both sides of approval. */
@Module
@InstallIn(SingletonComponent::class)
object SecurityModule {
    @Provides
    @Singleton
    fun keystoreKey(): KeystoreSecretKeyProvider = KeystoreSecretKeyProvider()

    @Provides
    @Singleton
    fun fieldCipher(key: KeystoreSecretKeyProvider): FieldCipher = AesGcmFieldCipher(key)

    @Provides
    @Singleton
    fun privacyInspector(
        @ApplicationContext context: Context,
        key: KeystoreSecretKeyProvider,
        dispatchers: DispatcherProvider,
    ): PrivacyInspector = AndroidPrivacyInspector(context, key, dispatchers.io)

    @Provides
    @Singleton
    fun announcer(@ApplicationContext context: Context): ApprovalAnnouncer = NotificationApprovalAnnouncer(context)

    @Provides
    @Singleton
    fun approvalManager(
        dao: ApprovalDao,
        cipher: FieldCipher,
        time: TimeProvider,
        ids: IdGenerator,
        announcer: ApprovalAnnouncer,
    ): ApprovalManager =
        ApprovalManager(RoomApprovalStore(dao), ApprovalSealer(cipher, time, ids), time, ids, announcer)

    @Provides
    fun requester(manager: ApprovalManager): ApprovalRequester = manager

    @Provides
    fun resolver(manager: ApprovalManager): ApprovalResolver = manager

    @Provides
    @Singleton
    fun auditStore(dao: AuditDao): RoomAuditStore = RoomAuditStore(dao)

    @Provides
    fun auditWriter(store: RoomAuditStore): AuditStore = store

    @Provides
    fun auditHistory(store: RoomAuditStore): AuditHistory = store

    @Provides
    fun toolJournal(dao: ToolJournalDao): ToolJournal = RoomToolJournal(dao)
}
