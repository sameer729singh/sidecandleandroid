package com.sidecandle.app.marketdata

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.sidecandle.app.SideCandleApplication
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/**
 * Automatically resumes manually started trading bots after device reboot or app update.
 * Only resumes bots the user explicitly started (`isEnabled == true && !isPaused`).
 */
class BotBootResumeReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        val supported = action == Intent.ACTION_BOOT_COMPLETED ||
            action == Intent.ACTION_LOCKED_BOOT_COMPLETED ||
            action == Intent.ACTION_MY_PACKAGE_REPLACED
        if (!supported) return

        val app = context.applicationContext as? SideCandleApplication ?: return
        val pendingResult = goAsync()
        CoroutineScope(SupervisorJob() + Dispatchers.IO).launch {
            try {
                app.container.resumeActiveBotsInBackground(
                    context = context.applicationContext,
                    fromBoot = true
                )
            } finally {
                pendingResult.finish()
            }
        }
    }
}
