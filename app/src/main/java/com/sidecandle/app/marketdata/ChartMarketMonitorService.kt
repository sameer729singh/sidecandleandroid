package com.sidecandle.app.marketdata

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
import com.sidecandle.app.domain.EngineStatus
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Play-policy compliant Foreground Data Sync Service (`foregroundServiceType="dataSync"`).
 * Keeps Side Candle's native real-time market feed, strategy monitoring engine, and manually
 * started trading bots active continuously in the background with a transparent notification.
 */
class ChartMarketMonitorService : Service() {

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var statusJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val app = application as? SideCandleApplication ?: return START_NOT_STICKY
        if (intent?.action == ACTION_STOP) {
            app.container.strategyMonitorEngine.stopMonitoring()
            serviceScope.launch {
                runCatching { app.container.preferences.setEngineStatus(EngineStatus.STOPPED) }
            }
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
            return START_NOT_STICKY
        }

        createChannels(this)
        val initialNotif = buildNotification(
            title = "Side Candle Background Runner",
            contentText = "Connecting to live market data..."
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                NOTIFICATION_ID,
                initialNotif,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
            )
        } else {
            startForeground(NOTIFICATION_ID, initialNotif)
        }

        app.container.marketDataEngine.ensureStarted()
        app.container.strategyMonitorEngine.startMonitoring()

        statusJob?.cancel()
        statusJob = serviceScope.launch {
            combine(
                app.container.marketDataEngine.snapshot,
                app.container.strategyMonitorEngine.state,
                app.container.repository.customStrategiesFlow,
                app.container.autoTradingOrchestrator.accountSnapshot,
                app.container.marketDataEngine.activeBackgroundStreams,
                app.container.emaTrendlineCoordinator.state,
                app.container.hedgeBotCoordinator.state
            ) { values ->
                val market = values[0] as MarketDataSnapshot
                val monitor = values[1] as ChartMonitorState
                @Suppress("UNCHECKED_CAST")
                val customBots = values[2] as List<com.sidecandle.app.db.CustomStrategyEntity>
                val account = values[3] as com.sidecandle.app.broker.BrokerAccountSnapshot
                @Suppress("UNCHECKED_CAST")
                val extraStreams = values[4] as Set<String>
                val emaState = values[5] as com.sidecandle.app.ematrendline.EmaTrendlineRuntimeState
                val hedgeState = values[6] as com.sidecandle.app.hedgebot.HedgeBotRuntimeState
                val emaActive = if (emaState.isEnabled && !emaState.isPaused && !emaState.emergencyStopped) 1 else 0
                val hedgeActive = if (hedgeState.config.isEnabled && hedgeState.status != com.sidecandle.app.hedgebot.HedgeBotStatus.PAUSED) 1 else 0
                val activeBots = customBots.count { it.isEnabled && !it.isPaused } + emaActive + hedgeActive
                val totalStreams = 1 + extraStreams.size
                val priceStr = market.currentPrice?.let {
                    MarketDataValidator.formatPrice(it, market.pricePrecision)
                } ?: "--"
                val equityStr = String.format(Locale.US, "$%,.2f", account.equity)
                val title = if (activeBots > 0) {
                    val streamTag = if (totalStreams > 1) " • $totalStreams Streams" else ""
                    "Side Candle • $activeBots Bot${if (activeBots == 1) "" else "s"} 24/7$streamTag"
                } else {
                    "Side Candle Chart Monitoring"
                }
                val lead = if (activeBots > 0) {
                    "${market.symbol} (${market.timeframe.label}) @ $priceStr"
                } else {
                    "${monitor.statusBadgeLabel(market.feedHealth)} • ${market.symbol} (${market.timeframe.label}) @ $priceStr"
                }
                title to "$lead • Equity $equityStr"
            }.collect { (title, summary) ->
                val nm = getSystemService(NotificationManager::class.java)
                nm?.notify(NOTIFICATION_ID, buildNotification(title, summary))
            }
        }

        return START_STICKY
    }

    /**
     * Android 15 (API 35+) `dataSync` foreground service timeout handler.
     * Stops cleanly before the system throws RemoteServiceException and posts a tap-to-resume prompt
     * if any bots are still marked running.
     */
    override fun onTimeout(startId: Int, fgsType: Int) {
        val app = application as? SideCandleApplication
        val appCtx = applicationContext
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            val activeCount = runCatching {
                val c = app?.container ?: return@runCatching 0
                val customCount = c.repository.getCustomStrategiesSnapshot().count { it.isEnabled && !it.isPaused }
                val emaSt = c.emaTrendlineCoordinator.state.value
                val emaCount = if (emaSt.isEnabled && !emaSt.isPaused && !emaSt.emergencyStopped) 1 else 0
                val hedgeSt = c.hedgeBotCoordinator.state.value
                val hedgeCount = if (hedgeSt.config.isEnabled && hedgeSt.status != com.sidecandle.app.hedgebot.HedgeBotStatus.PAUSED) 1 else 0
                customCount + emaCount + hedgeCount
            }.getOrDefault(0)
            if (activeCount > 0) {
                postTapToResumeNotification(
                    context = appCtx,
                    activeBotsCount = activeCount,
                    reason = "Android paused the background sync window. Tap to resume $activeCount active bot(s)."
                )
            }
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(startId)
    }

    override fun onDestroy() {
        statusJob?.cancel()
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun buildNotification(title: String, contentText: String): Notification {
        val openIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val openPending = PendingIntent.getActivity(
            this,
            0,
            openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopIntent = Intent(this, ChartMarketMonitorService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this,
            1,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(contentText)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(openPending)
            .addAction(0, "Stop", stopPending)
            .build()
    }

    companion object {
        private const val CHANNEL_ID = "side_candle_chart_monitor"
        private const val RESUME_CHANNEL_ID = "side_candle_bot_resume_prompt"
        private const val NOTIFICATION_ID = 4102
        private const val RESUME_NOTIFICATION_ID = 4103
        const val ACTION_START = "com.sidecandle.app.action.START_CHART_MONITOR"
        const val ACTION_STOP = "com.sidecandle.app.action.STOP_CHART_MONITOR"

        fun createChannels(context: Context) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val nm = context.getSystemService(NotificationManager::class.java) ?: return
                val monitorChannel = NotificationChannel(
                    CHANNEL_ID,
                    "Side Candle 24/7 Bot Runner",
                    NotificationManager.IMPORTANCE_LOW
                ).apply {
                    description = "Persistent status for live market stream and running trading bots"
                    setShowBadge(false)
                }
                val resumeChannel = NotificationChannel(
                    RESUME_CHANNEL_ID,
                    "Bot Auto-Resume Prompts",
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = "Alerts if Android pauses background execution so you can resume bots in one tap"
                    setShowBadge(true)
                }
                nm.createNotificationChannel(monitorChannel)
                nm.createNotificationChannel(resumeChannel)
            }
        }

        fun start(context: Context) {
            startSafely(context, fromBoot = false, activeBotsCount = 0)
        }

        /**
         * Starts the foreground service safely across Android 12–15+.
         * If the OS restricts background FGS launch (e.g., on Android 15 `BOOT_COMPLETED`),
         * catches the exception cleanly and posts a tap-to-resume notification instead of crashing.
         */
        fun startSafely(
            context: Context,
            fromBoot: Boolean = false,
            activeBotsCount: Int = 0
        ): Boolean {
            val intent = Intent(context, ChartMarketMonitorService::class.java).apply {
                action = ACTION_START
            }
            return try {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    context.startForegroundService(intent)
                } else {
                    context.startService(intent)
                }
                // Clear any previous resume prompt once service launches cleanly
                val nm = context.getSystemService(NotificationManager::class.java)
                nm?.cancel(RESUME_NOTIFICATION_ID)
                true
            } catch (e: Exception) {
                val isFgsBlocked = (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                    e is ForegroundServiceStartNotAllowedException) ||
                    e is SecurityException ||
                    e is IllegalStateException
                if (isFgsBlocked && (fromBoot || activeBotsCount > 0)) {
                    postTapToResumeNotification(
                        context = context,
                        activeBotsCount = activeBotsCount.coerceAtLeast(1),
                        reason = if (fromBoot) {
                            "Device restarted. Tap to resume ${activeBotsCount.coerceAtLeast(1)} active trading bot(s)."
                        } else {
                            "Tap to activate 24/7 background execution for your running bot(s)."
                        }
                    )
                }
                false
            }
        }

        fun postTapToResumeNotification(
            context: Context,
            activeBotsCount: Int,
            reason: String
        ) {
            createChannels(context)
            val openIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openPending = PendingIntent.getActivity(
                context,
                4103,
                openIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(context, RESUME_CHANNEL_ID)
                .setSmallIcon(R.mipmap.ic_launcher)
                .setContentTitle("Resume $activeBotsCount Active Trading Bot${if (activeBotsCount == 1) "" else "s"}")
                .setContentText(reason)
                .setStyle(NotificationCompat.BigTextStyle().bigText(reason))
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .setContentIntent(openPending)
                .build()
            val nm = context.getSystemService(NotificationManager::class.java)
            runCatching { nm?.notify(RESUME_NOTIFICATION_ID, notif) }
        }

        fun stop(context: Context) {
            val intent = Intent(context, ChartMarketMonitorService::class.java)
            runCatching { context.stopService(intent) }
        }
    }
}
