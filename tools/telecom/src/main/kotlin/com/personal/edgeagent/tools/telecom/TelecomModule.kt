package com.personal.edgeagent.tools.telecom

import android.content.Context
import com.personal.edgeagent.core.platform.IntentLauncher
import com.personal.edgeagent.domain.telecom.CallController
import com.personal.edgeagent.domain.telecom.CallPlacer
import com.personal.edgeagent.domain.telecom.DialerRole
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object TelecomModule {
    @Provides
    @Singleton
    fun callController(): CallController = TelecomCallController()

    @Provides
    @Singleton
    fun callPlacer(@ApplicationContext context: Context): CallPlacer = AndroidCallPlacer(context)

    @Provides
    @Singleton
    fun dialerRole(@ApplicationContext context: Context, launcher: IntentLauncher): DialerRole =
        AndroidDialerRole(context, launcher)
}
