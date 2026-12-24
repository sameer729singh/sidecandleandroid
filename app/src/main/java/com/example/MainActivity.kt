package com.example

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.Display
import android.view.View
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.ui.theme.SideCandleTheme
import com.sidecandle.app.SideCandleApplication
import com.sidecandle.app.exnessapi.ExnessApiService
import com.sidecandle.app.ui.SideCandleApp

class MainActivity : FragmentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
        )
        requestHighRefreshRate()
        handleIncomingIntent(intent)
        val app = application as? SideCandleApplication
        setContent {
            val useDarkTheme by (app?.container?.preferences?.useDarkThemeFlow)
                ?.collectAsStateWithLifecycle(initialValue = false)
                ?: androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf(false) }

            DisposableEffect(useDarkTheme) {
                enableEdgeToEdge(
                    statusBarStyle = if (useDarkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    },
                    navigationBarStyle = if (useDarkTheme) {
                        SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT)
                    }
                )
                onDispose {}
            }

            SideCandleTheme(darkTheme = useDarkTheme) {
                SideCandleApp()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        requestHighRefreshRate()
    }

    /**
     * Auto-requests the highest refresh rate mode matching the device's current physical resolution
     * (up to 120Hz) and votes for high frame rate on Android 15+ ARR displays.
     * Falls back cleanly to the system default on 60Hz/90Hz devices.
     */
    @Suppress("DEPRECATION")
    private fun requestHighRefreshRate() {
        runCatching {
            val activeDisplay: Display? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                display
            } else {
                windowManager?.defaultDisplay
            }
            if (activeDisplay != null) {
                val currentMode = activeDisplay.mode
                val bestMode = activeDisplay.supportedModes
                    .asSequence()
                    .filter {
                        it.physicalWidth == currentMode.physicalWidth &&
                            it.physicalHeight == currentMode.physicalHeight
                    }
                    .maxByOrNull { it.refreshRate }
                if (bestMode != null && bestMode.refreshRate > currentMode.refreshRate + 1f) {
                    val attrs = window.attributes
                    if (attrs.preferredDisplayModeId != bestMode.modeId) {
                        attrs.preferredDisplayModeId = bestMode.modeId
                        window.attributes = attrs
                    }
                } else if (bestMode != null && window.attributes.preferredRefreshRate < bestMode.refreshRate) {
                    val attrs = window.attributes
                    attrs.preferredRefreshRate = bestMode.refreshRate.coerceAtMost(120f)
                    window.attributes = attrs
                }
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.VANILLA_ICE_CREAM) {
                window.decorView.requestedFrameRate = View.REQUESTED_FRAME_RATE_CATEGORY_HIGH
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        val app = application as? SideCandleApplication ?: return
        val alertId = intent?.getLongExtra(EXTRA_OPEN_ALERT_ID, -1L) ?: -1L
        if (alertId > 0L) {
            app.container.alertCoordinator.requestOpenAlertDetails(alertId)
            intent?.removeExtra(EXTRA_OPEN_ALERT_ID)
        }
        val chartSymbol = intent?.getStringExtra(EXTRA_OPEN_CHART_SYMBOL)?.trim().orEmpty()
        if (chartSymbol.isNotEmpty()) {
            app.container.marketDataEngine.selectSymbol(chartSymbol)
            app.container.alertCoordinator.requestOpenChart(chartSymbol)
            intent?.removeExtra(EXTRA_OPEN_CHART_SYMBOL)
        }
        if (intent?.getBooleanExtra(ExnessApiService.EXTRA_OPEN_EXNESS_API, false) == true) {
            intent.removeExtra(ExnessApiService.EXTRA_OPEN_EXNESS_API)
        }
    }

    companion object {
        const val EXTRA_OPEN_ALERT_ID = "extra_open_alert_id"
        const val EXTRA_OPEN_CHART_SYMBOL = "extra_open_chart_symbol"
    }
}
