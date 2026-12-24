package com.sidecandle.app.alerts

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.sidecandle.app.SideCandleApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class AlertActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context?, intent: Intent?) {
        val ctx = context ?: return
        val alertId = intent?.getLongExtra(EXTRA_ALERT_ID, -1L) ?: -1L
        if (alertId <= 0L) return
        val app = ctx.applicationContext as? SideCandleApplication ?: return
        when (intent?.action) {
            ACTION_ACKNOWLEDGE -> app.container.alertCoordinator.resolveAlertAction(alertId, AlertAckStatus.ACKNOWLEDGED)
            ACTION_DISMISS -> app.container.alertCoordinator.resolveAlertAction(alertId, AlertAckStatus.DISMISSED)
            ACTION_APPROVE -> {
                app.container.alertCoordinator.resolveAlertAction(alertId, AlertAckStatus.ACKNOWLEDGED)
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        app.container.autoTradingOrchestrator.approveAndExecuteForAlertId(alertId)
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
        }
    }

    companion object {
        const val ACTION_ACKNOWLEDGE = "com.sidecandle.app.alerts.ACTION_ACKNOWLEDGE"
        const val ACTION_DISMISS = "com.sidecandle.app.alerts.ACTION_DISMISS"
        const val ACTION_APPROVE = "com.sidecandle.app.alerts.ACTION_APPROVE"
        private const val EXTRA_ALERT_ID = "extra_alert_id"

        fun createIntent(context: Context, alertId: Long, action: String): Intent =
            Intent(context, AlertActionReceiver::class.java).apply {
                this.action = action
                putExtra(EXTRA_ALERT_ID, alertId)
            }
    }
}
