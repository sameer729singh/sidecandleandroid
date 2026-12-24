package com.sidecandle.app.exnessapi

import android.app.ForegroundServiceStartNotAllowedException
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import com.example.MainActivity
import com.example.R
import com.sidecandle.app.SideCandleApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Play-policy compliant Foreground Data Sync Service (`foregroundServiceType="dataSync"`)
 * for official Exness Trader API auto-trading and WebSocket event monitoring.
 */
class ExnessApiService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var stateJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as? SideCandleApplication ?: return START_NOT_STICKY
        val coordinator = app.container.exnessApiCoordinator

        if (intent?.action == ACTION_STOP) {
            coordinator.stopAutoTrading(
                reason = "Stopped from notification.",
                notifyAlert = false
            )
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        createChannels(this)
        val initial = buildStatusNotification(
            context = this,
            title = "Exness API Auto-Trading",
            content = "Starting live Exness connection…"
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                initial,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, initial)
        }

        stateJob?.cancel()
        stateJob = serviceScope.launch {
            coordinator.uiState.collect { st ->
                val acctSuffix = st.accountId.ifBlank { "--" }
                val modeTag = if (st.autoTradingRunning) "ON" else "PAUSED"
                val title = "Exness API • $modeTag • #$acctSuffix"
                val bal = String.format(Locale.US, "%.2f", st.accountState.balanceDouble)
                val eq = String.format(Locale.US, "%.2f", st.accountState.equityDouble)
                val cur = st.accountInfo?.currency.orEmpty()
                val connTag = if (st.exnessAuthenticated) "Verified" else "Unverified"
                val content = "Bal $bal · Eq $eq $cur · ${st.openPositions.size} open · ${st.dailyTrades}/${st.settings.maxTradesPerDay} today ($connTag)"
                val nm = getSystemService(NotificationManager::class.java)
                nm?.notify(NOTIFICATION_ID, buildStatusNotification(this@ExnessApiService, title, content))
            }
        }

        return START_STICKY
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        val app = application as? SideCandleApplication
        app?.container?.exnessApiCoordinator?.stopAutoTrading(
            reason = "Android paused the foreground service after system timeout. Open app to resume.",
            notifyAlert = true
        )
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stateJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_STATUS = "exness_api_status"
        const val CHANNEL_ALERT = "exness_api_alerts"
        const val NOTIFICATION_ID = 4208
        const val ALERT_NOTIFICATION_ID = 4209
        const val ACTION_STOP = "com.sidecandle.app.exnessapi.ACTION_STOP"
        const val EXTRA_OPEN_EXNESS_API = "extra_open_exness_api"

        fun createChannels(context: Context) {
            val nm = context.getSystemService(NotificationManager::class.java) ?: return
            val statusChannel = NotificationChannel(
                CHANNEL_STATUS,
                "Exness API Status",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Persistent status while official Exness API auto trading is running."
            }
            val alertChannel = NotificationChannel(
                CHANNEL_ALERT,
                "Exness API Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when an Exness order fails, hits daily limits, or pauses."
            }
            nm.createNotificationChannel(statusChannel)
            nm.createNotificationChannel(alertChannel)
        }

        fun startSafely(context: Context): Boolean = try {
            context.startForegroundService(Intent(context, ExnessApiService::class.java))
            true
        } catch (_: ForegroundServiceStartNotAllowedException) {
            false
        } catch (_: Throwable) {
            false
        }

        fun stopSafely(context: Context) {
            runCatching {
                context.stopService(Intent(context, ExnessApiService::class.java))
            }
        }

        fun postAlertNotification(context: Context, title: String, message: String) {
            runCatching {
                createChannels(context)
                val openIntent = Intent(context, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                    putExtra(EXTRA_OPEN_EXNESS_API, true)
                }
                val openPi = PendingIntent.getActivity(
                    context,
                    4212,
                    openIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                val cleanMsg = ExnessSecretScrubber.scrub(message)
                val notif = NotificationCompat.Builder(context, CHANNEL_ALERT)
                    .setSmallIcon(R.mipmap.ic_launcher)
                    .setContentTitle(title)
                    .setContentText(cleanMsg)
                    .setStyle(NotificationCompat.BigTextStyle().bigText(cleanMsg))
                    .setPriority(NotificationCompat.PRIORITY_HIGH)
                    .setAutoCancel(true)
                    .setContentIntent(openPi)
                    .build()
                context.getSystemService(NotificationManager::class.java)?.notify(ALERT_NOTIFICATION_ID, notif)
            }
        }

        private fun buildStatusNotification(
            context: Context,
            title: String,
            content: String
        ): Notification {
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
                putExtra(EXTRA_OPEN_EXNESS_API, true)
            }
            val openPi = PendingIntent.getActivity(
                context,
                4210,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val stopIntent = Intent(context, ExnessApiService::class.java).apply {
                action = ACTION_STOP
            }
            val stopPi = PendingIntent.getService(
                context,
                4211,
                stopIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            return NotificationCompat.Builder(context, CHANNEL_STATUS)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle(title)
                .setContentText(ExnessSecretScrubber.scrub(content))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setContentIntent(openPi)
                .addAction(0, "Open Exness API", openPi)
                .addAction(0, "STOP", stopPi)
                .build()
        }
    }
}
