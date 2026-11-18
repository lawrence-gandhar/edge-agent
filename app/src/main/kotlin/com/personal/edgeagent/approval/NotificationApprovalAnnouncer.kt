package com.personal.edgeagent.approval

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.personal.edgeagent.MainActivity
import com.personal.edgeagent.domain.security.ApprovalAnnouncer
import com.personal.edgeagent.domain.security.RiskLevel
import com.personal.edgeagent.presentation.navigation.Destination

/** The channel prefix `ea_` keeps the app's own notifications out of the notification tools' view. */
const val APPROVAL_CHANNEL_ID = "ea_approvals"
const val EXTRA_ROUTE = "route"
private const val NOTIFICATION_ID = 4_001

/**
 * Tells the person that something is waiting for them. The notification deliberately has no Approve button and no
 * details: it only opens the Approval Centre, where the decision is made behind a secure window.
 */
class NotificationApprovalAnnouncer(private val context: Context) : ApprovalAnnouncer {
    override fun announce(toolName: String, risk: RiskLevel) {
        val manager = context.getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(APPROVAL_CHANNEL_ID, "Approval requests", NotificationManager.IMPORTANCE_HIGH),
        )
        val notification = Notification.Builder(context, APPROVAL_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("An action needs your approval")
            .setContentText("$toolName (${risk.name.lowercase()} risk). Open the app to decide.")
            .setContentIntent(openApprovalCentre())
            .setAutoCancel(true)
            .build()
        // Without the notification permission Android drops this silently; the request is still in the Centre.
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun openApprovalCentre(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java)
            .putExtra(EXTRA_ROUTE, Destination.Approvals.route)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        return PendingIntent.getActivity(context, 0, intent, flags)
    }
}
