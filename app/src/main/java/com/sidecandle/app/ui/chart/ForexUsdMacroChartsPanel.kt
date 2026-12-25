package com.sidecandle.app.ui.chart

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.view.ViewGroup
import android.webkit.WebChromeClient
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.R
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonContainer
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.DarkPrimary
import com.example.ui.theme.SideCandleTheme
import java.net.URI
import java.util.Locale

enum class ChartViewMode {
    LIVE,
    USD_MACRO
}

enum class ForexUsdChartPage(
    val chipLabel: String,
    val title: String,
    val url: String
) {
    OVERVIEW(
        chipLabel = "Overview",
        title = "USD Currency Market Overview",
        url = "https://idouble.github.io/Forex-USD-Currency-Market-Chart"
    ),
    FED_FUNDS(
        chipLabel = "Fed Funds",
        title = "US Federal Funds Rate",
        url = "https://idouble.github.io/Forex-USD-Currency-Market-Chart/USFEDFUNDSRATE"
    ),
    USD_CHF(
        chipLabel = "USD/CHF",
        title = "USD / CHF Chart",
        url = "https://idouble.github.io/Forex-USD-Currency-Market-Chart/USDCHF"
    ),
    USD_EUR(
        chipLabel = "USD/EUR",
        title = "USD / EUR Chart",
        url = "https://idouble.github.io/Forex-USD-Currency-Market-Chart/USDEUR"
    ),
    USD_GBP(
        chipLabel = "USD/GBP",
        title = "USD / GBP Chart",
        url = "https://idouble.github.io/Forex-USD-Currency-Market-Chart/USDGBP"
    ),
    USD_JPY(
        chipLabel = "USD/JPY",
        title = "USD / JPY Chart",
        url = "https://idouble.github.io/Forex-USD-Currency-Market-Chart/USDJPY"
    ),
    USD_CAD(
        chipLabel = "USD/CAD",
        title = "USD / CAD Chart",
        url = "https://idouble.github.io/Forex-USD-Currency-Market-Chart/USDCAD"
    )
}

/**
 * Pure-Kotlin strict navigation policy confining the embedded WebView to HTTPS URLs
 * under https://idouble.github.io/Forex-USD-Currency-Market-Chart.
 */
object ForexUsdChartUrlPolicy {
    const val ALLOWED_HOST: String = "idouble.github.io"
    const val ALLOWED_PATH_PREFIX: String = "/Forex-USD-Currency-Market-Chart"

    fun isAllowedNavigationUrl(rawUrl: String?): Boolean {
        val candidate = rawUrl?.trim().orEmpty()
        if (candidate.isEmpty() || candidate.contains('\\')) return false
        val parsed = runCatching { URI(candidate) }.getOrNull() ?: return false
        val scheme = parsed.scheme?.lowercase(Locale.US) ?: return false
        if (scheme != "https") return false
        if (parsed.userInfo != null) return false
        val port = parsed.port
        if (port != -1 && port != 443) return false
        val host = parsed.host?.lowercase(Locale.US) ?: return false
        if (host != ALLOWED_HOST) return false
        val rawPath = parsed.rawPath.orEmpty()
        if (rawPath.isEmpty()) return false
        val normalizedPath = runCatching { URI(null, null, rawPath, null).normalize().path }
            .getOrNull() ?: return false
        if (normalizedPath.contains("..")) return false
        return normalizedPath == ALLOWED_PATH_PREFIX ||
            normalizedPath.startsWith("$ALLOWED_PATH_PREFIX/")
    }
}

/**
 * Compact segmented mode switcher rendered at the top of the Chart screen.
 */
@Composable
fun ChartViewModeToggle(
    mode: ChartViewMode,
    onSelectMode: (ChartViewMode) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = SideCandleTheme.palette
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .widthIn(max = 920.dp),
        shape = RoundedCornerShape(14.dp),
        color = palette.cardSurface,
        border = BorderStroke(1.dp, palette.hairline)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            ChartModeSegmentButton(
                label = stringResource(R.string.chart_mode_live),
                selected = mode == ChartViewMode.LIVE,
                onClick = { onSelectMode(ChartViewMode.LIVE) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("chart_view_mode_live")
            )
            ChartModeSegmentButton(
                label = stringResource(R.string.chart_mode_usd_macro),
                selected = mode == ChartViewMode.USD_MACRO,
                onClick = { onSelectMode(ChartViewMode.USD_MACRO) },
                modifier = Modifier
                    .weight(1f)
                    .testTag("chart_view_mode_usd_macro")
            )
        }
    }
}

@Composable
private fun ChartModeSegmentButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) DarkPrimary else Color.Transparent,
        modifier = modifier.heightIn(min = 48.dp)
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) Color.Black else MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/**
 * Sandboxed, host-restricted WebView panel hosting the 7 Forex USD GitHub Pages charts.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun ForexUsdMacroChartsPanel(
    selectedPage: ForexUsdChartPage,
    onSelectPage: (ForexUsdChartPage) -> Unit,
    modifier: Modifier = Modifier
) {
    val palette = SideCandleTheme.palette
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var lastLoadedUrl by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var isLoading by remember { mutableStateOf(true) }
    var canGoBack by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var blockedNotice by remember { mutableStateOf<String?>(null) }
    var reloadNonce by remember { mutableIntStateOf(0) }

    BackHandler(enabled = canGoBack) {
        val wv = webViewRef
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            webViewRef?.let { wv ->
                wv.stopLoading()
                wv.webChromeClient = null
                wv.webViewClient = WebViewClient()
                wv.clearHistory()
                (wv.parent as? ViewGroup)?.removeView(wv)
                wv.destroy()
            }
            webViewRef = null
            lastLoadedUrl = null
        }
    }

    LaunchedEffect(selectedPage, reloadNonce, webViewRef) {
        val wv = webViewRef ?: return@LaunchedEffect
        val targetUrl = selectedPage.url
        if (!ForexUsdChartUrlPolicy.isAllowedNavigationUrl(targetUrl)) {
            errorMessage = "Blocked invalid chart URL."
            isLoading = false
            return@LaunchedEffect
        }
        val shouldForceReload = reloadNonce > 0 && lastLoadedUrl == targetUrl
        if (lastLoadedUrl != targetUrl || shouldForceReload) {
            errorMessage = null
            blockedNotice = null
            isLoading = true
            progress = 10
            lastLoadedUrl = targetUrl
            wv.loadUrl(targetUrl)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .widthIn(max = 920.dp)
            .padding(start = 16.dp, end = 16.dp, bottom = 96.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        // Scrollable 7-chart selector chip bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .testTag("usd_macro_chip_bar"),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ForexUsdChartPage.entries.forEach { page ->
                val isSelected = page == selectedPage
                Surface(
                    onClick = {
                        if (page != selectedPage) {
                            onSelectPage(page)
                        } else {
                            reloadNonce++
                        }
                    },
                    shape = CircleShape,
                    color = if (isSelected) DarkPrimary else palette.cardSurface,
                    border = BorderStroke(
                        width = if (isSelected) 0.dp else 1.dp,
                        color = if (isSelected) Color.Transparent else palette.hairline
                    ),
                    modifier = Modifier
                        .heightIn(min = 48.dp)
                        .testTag("usd_macro_chip_${page.name.lowercase(Locale.US)}")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    ) {
                        Text(
                            text = page.chipLabel,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = if (isSelected) Color.Black else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }

        // Main bordered WebView container card
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f),
            shape = RoundedCornerShape(18.dp),
            color = palette.cardSurface,
            border = BorderStroke(1.dp, palette.hairline)
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                // Compact toolbar with host lock indicator, Back, and Reload
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = selectedPage.title,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Lock,
                                contentDescription = null,
                                tint = BullishEmerald,
                                modifier = Modifier.size(12.dp)
                            )
                            Text(
                                text = ForexUsdChartUrlPolicy.ALLOWED_HOST,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    IconButton(
                        onClick = {
                            val wv = webViewRef
                            if (wv != null && wv.canGoBack()) {
                                wv.goBack()
                            }
                        },
                        enabled = canGoBack,
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("usd_macro_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = stringResource(R.string.usd_macro_back_desc)
                        )
                    }

                    IconButton(
                        onClick = { reloadNonce++ },
                        modifier = Modifier
                            .size(48.dp)
                            .testTag("usd_macro_reload_button")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = stringResource(R.string.usd_macro_reload_desc)
                        )
                    }
                }

                // Determinate load progress bar
                AnimatedVisibility(
                    visible = isLoading && errorMessage == null,
                    enter = fadeIn(),
                    exit = fadeOut()
                ) {
                    LinearProgressIndicator(
                        progress = { (progress.coerceIn(5, 100)) / 100f },
                        color = DarkPrimary,
                        trackColor = palette.hairline,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(3.dp)
                            .testTag("usd_macro_progress_bar")
                    )
                }

                // Non-blocking notice when a link tries to leave idouble.github.io
                AnimatedVisibility(visible = blockedNotice != null) {
                    Surface(
                        color = BearishCrimsonContainer.copy(alpha = 0.5f),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("usd_macro_blocked_banner")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 12.dp, end = 4.dp, top = 4.dp, bottom = 4.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.ErrorOutline,
                                contentDescription = null,
                                tint = BearishCrimson,
                                modifier = Modifier.size(16.dp)
                            )
                            Text(
                                text = blockedNotice.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                color = BearishCrimson,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(
                                onClick = { blockedNotice = null },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = stringResource(R.string.usd_macro_dismiss_desc),
                                    tint = BearishCrimson,
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                ) {
                    AndroidView(
                        modifier = Modifier
                            .fillMaxSize()
                            .testTag("usd_macro_webview"),
                        factory = { ctx ->
                            WebView(ctx).apply {
                                layoutParams = ViewGroup.LayoutParams(
                                    ViewGroup.LayoutParams.MATCH_PARENT,
                                    ViewGroup.LayoutParams.MATCH_PARENT
                                )
                                settings.javaScriptEnabled = true
                                settings.domStorageEnabled = true
                                settings.databaseEnabled = false
                                settings.allowFileAccess = false
                                settings.allowContentAccess = false
                                @Suppress("DEPRECATION")
                                settings.allowFileAccessFromFileURLs = false
                                @Suppress("DEPRECATION")
                                settings.allowUniversalAccessFromFileURLs = false
                                settings.mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                                settings.setSupportMultipleWindows(false)
                                settings.javaScriptCanOpenWindowsAutomatically = false
                                settings.loadWithOverviewMode = true
                                settings.useWideViewPort = true
                                settings.builtInZoomControls = true
                                settings.displayZoomControls = false
                                settings.cacheMode = WebSettings.LOAD_DEFAULT
                                isVerticalScrollBarEnabled = true

                                webChromeClient = object : WebChromeClient() {
                                    override fun onProgressChanged(view: WebView?, newProgress: Int) {
                                        progress = newProgress
                                        if (newProgress >= 100) {
                                            isLoading = false
                                        }
                                        canGoBack = view?.canGoBack() == true
                                    }
                                }

                                webViewClient = object : WebViewClient() {
                                    override fun shouldOverrideUrlLoading(
                                        view: WebView?,
                                        request: WebResourceRequest?
                                    ): Boolean {
                                        val nextUrl = request?.url?.toString()
                                        return if (ForexUsdChartUrlPolicy.isAllowedNavigationUrl(nextUrl)) {
                                            false
                                        } else {
                                            blockedNotice = "External link blocked. Restricted to ${ForexUsdChartUrlPolicy.ALLOWED_HOST}."
                                            true
                                        }
                                    }

                                    override fun onPageStarted(
                                        view: WebView?,
                                        url: String?,
                                        favicon: Bitmap?
                                    ) {
                                        isLoading = true
                                        errorMessage = null
                                        canGoBack = view?.canGoBack() == true
                                    }

                                    override fun onPageFinished(view: WebView?, url: String?) {
                                        isLoading = false
                                        progress = 100
                                        canGoBack = view?.canGoBack() == true
                                    }

                                    override fun onReceivedError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        error: WebResourceError?
                                    ) {
                                        if (request?.isForMainFrame == true) {
                                            isLoading = false
                                            val desc = error?.description?.toString()?.takeIf { it.isNotBlank() }
                                                ?: "Could not load chart page."
                                            errorMessage = desc
                                        }
                                    }

                                    override fun onReceivedHttpError(
                                        view: WebView?,
                                        request: WebResourceRequest?,
                                        errorResponse: WebResourceResponse?
                                    ) {
                                        if (request?.isForMainFrame == true && (errorResponse?.statusCode ?: 0) >= 400) {
                                            isLoading = false
                                            errorMessage = "Chart server returned HTTP ${errorResponse?.statusCode}."
                                        }
                                    }
                                }

                                webViewRef = this
                            }
                        }
                    )

                    if (errorMessage != null) {
                        Surface(
                            color = palette.cardSurface,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("usd_macro_error_state")
                        ) {
                            Column(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .padding(24.dp),
                                verticalArrangement = Arrangement.Center,
                                horizontalAlignment = Alignment.CenterHorizontally
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.ErrorOutline,
                                    contentDescription = null,
                                    tint = BearishCrimson,
                                    modifier = Modifier.size(40.dp)
                                )
                                Spacer(modifier = Modifier.height(12.dp))
                                Text(
                                    text = stringResource(R.string.usd_macro_error_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(6.dp))
                                Text(
                                    text = errorMessage.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    textAlign = TextAlign.Center
                                )
                                Spacer(modifier = Modifier.height(16.dp))
                                Button(
                                    onClick = { reloadNonce++ },
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = DarkPrimary,
                                        contentColor = Color.Black
                                    ),
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier
                                        .heightIn(min = 48.dp)
                                        .testTag("usd_macro_retry_button")
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Refresh,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text(
                                        text = stringResource(R.string.usd_macro_retry),
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}
