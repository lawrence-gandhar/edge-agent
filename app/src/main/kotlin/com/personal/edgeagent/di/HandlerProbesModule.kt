package com.personal.edgeagent.di

import android.content.Context
import android.content.Intent
import android.provider.AlarmClock
import androidx.core.net.toUri
import com.personal.edgeagent.capability.PredicateProbe
import com.personal.edgeagent.domain.Capability
import com.personal.edgeagent.domain.CapabilityProbe
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet

/** Probes that check whether an installed app can handle the Intents later phases will send. */
@Module
@InstallIn(SingletonComponent::class)
object HandlerProbesModule {
    @Provides @IntoSet
    fun alarmHandler(@ApplicationContext context: Context): CapabilityProbe =
        handlerProbe(context, Capability.SET_ALARM_HANDLER, "No clock app", Intent(AlarmClock.ACTION_SET_ALARM))

    @Provides @IntoSet
    fun smsHandler(@ApplicationContext context: Context): CapabilityProbe =
        handlerProbe(context, Capability.SMS_HANDLER, "No messaging app", smsIntent())

    @Provides @IntoSet
    fun webSearchHandler(@ApplicationContext context: Context): CapabilityProbe =
        handlerProbe(context, Capability.WEB_SEARCH_HANDLER, "No web search app", Intent(Intent.ACTION_WEB_SEARCH))
}

private fun smsIntent() = Intent(Intent.ACTION_SENDTO, "smsto:".toUri())

private fun handlerProbe(context: Context, capability: Capability, reason: String, intent: Intent): CapabilityProbe =
    PredicateProbe(capability, reason) { intent.resolveActivity(context.packageManager) != null }
