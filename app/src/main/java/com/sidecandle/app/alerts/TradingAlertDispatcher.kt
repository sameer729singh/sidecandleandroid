package com.sidecandle.app.alerts

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import com.example.R
import com.sidecandle.app.db.TradingAlertEntity

/**
 * Dispatches real-time trading alerts via high-priority Android Notification Channels with
 * full-screen intents (for lock-screen, background, and over-TradingView delivery) and
 * direct full-screen activity launch when allowed by Android.
 */
class TradingAlertDispatcher(private val context: Context) {

    init {
        ensureChannels()
    }

    fun ensureChannels() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return

        val fullScreenChannel = NotificationChannel(
            CHANNEL_FULLSCREEN_ALERTS,
            context.getString(R.string.channel_trading_alerts_name),
            NotificationManager.IMPORTANCE_HIGH
        ).apply {
            description = context.getString(R.string.channel_trading_alerts_desc)
            lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            setBypassDnd(true)
            enableVibration(true)
            setShowBadge(true)
        }

        val infoChannel = NotificationChannel(
            CHANNEL_STANDARD_ALERTS,
            context.getString(R.string.channel_trading_alerts_info_name),
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = context.getString(R.string.channel_trading_alerts_info_desc)
            lockscreenVisibility = NotificationCompat.VISIBILITY_PUBLIC
            setShowBadge(true)
        }

        manager.createNotificationChannel(fullScreenChannel)
        manager.createNotificationChannel(infoChannel)
    }

    fun dispatch(
        alert: TradingAlertEntity,
        preferences: AlertPreferences,
        showApproveAction: Boolean = false
    ) {
        ensureChannels()
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        val alertType = TradingAlertType.fromRaw(alert.alertType)
        val priority = AlertPriority.fromRaw(alert.priority)
        val wantsFullScreen = preferences.shouldLaunchFullScreen(alertType, priority)

        val alertIntent = TradingAlertActivity.createIntent(context, alert)
        val requestCode = notificationIdFor(alert.id)

        val contentPendingIntent = PendingIntent.getActivity(
            context,
            requestCode,
            alertIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val ackPendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode + 10_000,
            AlertActionReceiver.createIntent(context, alert.id, AlertActionReceiver.ACTION_ACKNOWLEDGE),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val dismissPendingIntent = PendingIntent.getBroadcast(
            context,
            requestCode + 20_000,
            AlertActionReceiver.createIntent(context, alert.id, AlertActionReceiver.ACTION_DISMISS),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val priceLabel = alert.detectedPrice?.let { " @ ${SmartAlertEngine.formatPrice(it)}" } ?: ""
        val subtitle = "${alert.instrument} (${alert.timeframe})$priceLabel • ${alert.strategyName}"
        val channelId = if (wantsFullScreen) CHANNEL_FULLSCREEN_ALERTS else CHANNEL_STANDARD_ALERTS

        val builder = NotificationCompat.Builder(context, channelId)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle("[${alertType.badge}] ${alert.title}")
            .setContentText(subtitle)
            .setStyle(
                NotificationCompat.BigTextStyle()
                    .bigText("$subtitle\n${alert.reason}")
            )
            .setPriority(
                if (wantsFullScreen) NotificationCompat.PRIORITY_MAX
                else NotificationCompat.PRIORITY_DEFAULT
            )
            .setCategory(
                if (wantsFullScreen) NotificationCompat.CATEGORY_ALARM
                else NotificationCompat.CATEGORY_STATUS
            )
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .setContentIntent(contentPendingIntent)

        val isActionableSignal = alertType == TradingAlertType.BUY || alertType == TradingAlertType.SELL
        if (showApproveAction && isActionableSignal) {
            val approvePendingIntent = PendingIntent.getBroadcast(
                context,
                requestCode + 30_000,
                AlertActionReceiver.createIntent(context, alert.id, AlertActionReceiver.ACTION_APPROVE),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(0, "APPROVE", approvePendingIntent)
        }
        builder.addAction(0, "ACKNOWLEDGE", ackPendingIntent)
        builder.addAction(0, "DISMISS", dismissPendingIntent)

        if (wantsFullScreen) {
            builder.setFullScreenIntent(contentPendingIntent, true)
        }

        runCatching {
            manager.notify(requestCode, builder.build())
        }

        // Launch the full-screen alert Activity directly when screen is interactive or
        // full-screen intent permission is granted; notification full-screen intent handles lock screen.
        if (wantsFullScreen) {
            val pm = context.getSystemService(PowerManager::class.java)
            val screenInteractive = pm?.isInteractive ?: true
            val canStartFromBg = canUseFullScreenIntent(context)
            if (screenInteractive || canStartFromBg) {
                runCatching {
                    context.startActivity(alertIntent)
                }
            }
        }
    }

    fun cancelNotification(alertId: Long) {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        runCatching {
            manager.cancel(notificationIdFor(alertId))
        }
    }

    companion object {
        const val CHANNEL_FULLSCREEN_ALERTS = "side_candle_alerts_fullscreen_v1"
        const val CHANNEL_STANDARD_ALERTS = "side_candle_alerts_standard_v1"

        fun notificationIdFor(alertId: Long): Int = 52_000 + (alertId % 9_000L).toInt()

        fun canUseFullScreenIntent(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val nm = context.getSystemService(NotificationManager::class.java)
                nm?.canUseFullScreenIntent() ?: false
            } else {
                true
            }
        }
    }
}
