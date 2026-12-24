package com.example

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Verifies core Android resources, manifest compliance (zero legacy screen-capture / overlay /
 * accessibility dependencies), and the bundled Lightweight Charts v4 web asset offline on JVM.
 */
class ExampleRobolectricTest {

    private fun resolveAppFile(relativePath: String): File {
        val candidates = listOf(
            File(relativePath),
            File("app/$relativePath")
        )
        return candidates.firstOrNull { it.exists() }
            ?: error("Could not locate $relativePath from working dir ${File(".").absolutePath}")
    }

    @Test
    fun `strings xml declares Side Candle app name`() {
        val stringsXml = resolveAppFile("src/main/res/values/strings.xml").readText()
        assertTrue(
            "Expected app_name to be Side Candle",
            stringsXml.contains("<string name=\"app_name\">Side Candle</string>")
        )
    }

    @Test
    fun `manifest removes legacy screen capture and declares native chart services`() {
        val manifest = resolveAppFile("src/main/AndroidManifest.xml").readText()

        // Zero legacy screen capture, overlay, accessibility, or TradingView scraping
        assertFalse(manifest.contains("SYSTEM_ALERT_WINDOW"))
        assertFalse(manifest.contains("FOREGROUND_SERVICE_MEDIA_PROJECTION"))
        assertFalse(manifest.contains("BIND_ACCESSIBILITY_SERVICE"))
        assertFalse(manifest.contains("com.tradingview"))

        // Required native Side Candle components & Play-policy compliant dataSync foreground service
        assertTrue(manifest.contains("com.sidecandle.app.marketdata.ChartMarketMonitorService"))
        assertTrue(manifest.contains("android:foregroundServiceType=\"dataSync\""))
        assertTrue(manifest.contains("com.sidecandle.app.alerts.TradingAlertActivity"))
        assertTrue(manifest.contains("com.sidecandle.app.customstrategy.IsolatedStrategySandboxService"))
        assertTrue(manifest.contains("android:process=\":strategy_sandbox\""))
    }

    @Test
    fun `native trading chart asset uses Lightweight Charts v4 with live render hooks`() {
        val html = resolveAppFile("src/main/assets/chart/trading_chart.html").readText()

        assertTrue(html.contains("lightweight-charts@4.2.3"))
        assertTrue(html.contains("window.renderChartData"))
        assertTrue(html.contains("window.fitChartContent"))
        assertTrue(html.contains("addCandlestickSeries"))
        assertTrue(html.contains("addLineSeries"))
        assertTrue(html.contains("addAreaSeries"))
        assertTrue(html.contains("activeOscType"))
        assertTrue(html.contains("candles.length === 0"))
        assertFalse("Must not embed external TradingView widget iframe", html.contains("tradingview.com/widget"))
    }
}
