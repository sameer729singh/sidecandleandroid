package com.sidecandle.app.ui.home

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.TrendingDown
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.filled.AttachMoney
import androidx.compose.material.icons.filled.CandlestickChart
import androidx.compose.material.icons.filled.CurrencyBitcoin
import androidx.compose.material.icons.filled.NotificationsNone
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material.icons.filled.SwapHoriz
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.SideCandleTheme
import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.db.BrokerPositionEntity
import com.sidecandle.app.hedgebot.HedgeBotEngine
import com.sidecandle.app.ui.SideCandleUiState
import com.sidecandle.app.ui.components.FintechCard
import com.sidecandle.app.ui.components.MidnightNavyHeroCard
import com.sidecandle.app.ui.components.MiniSparkline
import com.sidecandle.app.ui.components.ModeStatusPill
import com.sidecandle.app.ui.components.SoftPillBadge
import com.sidecandle.app.ui.components.SplitCurrencyText
import com.sidecandle.app.ui.components.tabular
import java.time.LocalTime
import java.util.Locale
import kotlin.math.abs

private data class HomeActivityRow(
    val id: String,
    val symbol: String,
    val subtitle: String,
    val pnlUsd: Double
)

@Composable
fun HomeDashboardScreen(
    state: SideCandleUiState,
    userDisplayName: String?,
    userEmail: String?,
    isLiveMode: Boolean,
    onOpenSettings: () -> Unit,
    onOpenLiveChart: () -> Unit,
    onOpenTrade: () -> Unit,
    onOpenBots: () -> Unit,
    onOpenHedgeBot: () -> Unit,
    onOpenOpenTrades: () -> Unit,
    onOpenAlerts: () -> Unit,
    exnessTradingRepository: com.sidecandle.app.exnessapi.ExnessTradingRepository? = null,
    modifier: Modifier = Modifier
) {
    val palette = SideCandleTheme.palette
    val account = state.brokerAccount
    val exnessState = exnessTradingRepository?.let { repo ->
        val collected by repo.state.collectAsStateWithLifecycle()
        collected
    }
    val exnessMode = exnessState?.accountMode
        ?: if (account.connected) com.sidecandle.app.exnessapi.ExnessAccountMode.DEMO
        else com.sidecandle.app.exnessapi.ExnessAccountMode.DISCONNECTED
    val activeBasket = state.hedgeBotState.activeBasket

    val (displayName, firstName, initials) = remember(userDisplayName, userEmail) {
        val raw = userDisplayName?.trim().takeIf { !it.isNullOrEmpty() }
            ?: userEmail?.substringBefore('@')?.replace('.', ' ')?.trim()
            ?: "Trader"
        val parts = raw.split(Regex("\\s+")).filter { it.isNotBlank() }
        val first = parts.firstOrNull()?.replaceFirstChar { it.uppercaseChar() } ?: "Trader"
        val formatted = if (parts.size >= 2) {
            "$first ${parts.last().first().uppercaseChar()}."
        } else first
        val init = buildString {
            parts.take(2).forEach { append(it.first().uppercaseChar()) }
        }.ifEmpty { "SC" }
        Triple(formatted, first, init)
    }

    val greeting = remember(firstName) {
        val hour = LocalTime.now().hour
        val period = when {
            hour < 12 -> "Good morning"
            hour < 17 -> "Good afternoon"
            else -> "Good evening"
        }
        "$period, $firstName"
    }

    val todayPnl = remember(exnessState?.dealsHistory, state.brokerAccount.floatingPnlUsd, state.closedBrokerPositions) {
        if (exnessTradingRepository != null && exnessMode.isConnected) {
            exnessTradingRepository.computeTodayDealsPnl() + state.brokerAccount.floatingPnlUsd
        } else {
            0.0
        }
    }

    val recentRows = remember(exnessState?.dealsHistory, exnessState?.openPositions, activeBasket) {
        val list = mutableListOf<HomeActivityRow>()
        activeBasket?.let { b ->
            list.add(
                HomeActivityRow(
                    id = "active_${b.basketId}",
                    symbol = b.symbol,
                    subtitle = "Hedge Basket · ${b.totalLegs} legs",
                    pnlUsd = b.netBasketPnlUsd
                )
            )
        }
        exnessState?.openPositions?.take(3)?.forEach { pos ->
            list.add(
                HomeActivityRow(
                    id = "ex_open_${pos.positionId}",
                    symbol = pos.instrument,
                    subtitle = "${pos.direction.uppercase(Locale.US)} ${pos.volume}",
                    pnlUsd = pos.profit.toDoubleOrNull() ?: 0.0
                )
            )
        }
        exnessState?.dealsHistory?.take(5)?.forEach { deal ->
            list.add(
                HomeActivityRow(
                    id = "ex_deal_${deal.dealId}",
                    symbol = deal.instrument.ifBlank { "--" },
                    subtitle = "Deal · ${deal.side.uppercase(Locale.US)}",
                    pnlUsd = deal.profit.toDoubleOrNull() ?: 0.0
                )
            )
        }
        list.take(5)
    }

    val balanceSpark = remember(exnessState?.dealsHistory, account.equity, exnessMode) {
        if (exnessTradingRepository != null && exnessMode.isConnected) {
            exnessTradingRepository.computeEquitySparkline()
        } else {
            emptyList()
        }
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .background(palette.background)
            .widthIn(max = 780.dp)
            .testTag("home_dashboard_screen"),
        contentPadding = PaddingValues(start = 20.dp, top = 16.dp, end = 20.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp)
    ) {
        // 1. Top Identity Header (Solid #4D8EFF avatar, Side S. + EXNESS LIVE pill, circular bordered settings button)
        item(key = "home_greeting_bar") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .clickable(onClick = onOpenSettings)
                        .padding(vertical = 2.dp)
                        .testTag("home_profile_settings_button")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(if (palette.isDark) Color(0xFF4D8EFF) else palette.royalBlue)
                    ) {
                        Text(
                            text = initials,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (palette.isDark) Color(0xFF001C46) else Color.White
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = palette.textPrimary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            ModeStatusPill(exnessMode = exnessMode, onClick = onOpenSettings)
                        }
                        Text(
                            text = greeting,
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                Surface(
                    onClick = onOpenSettings,
                    shape = CircleShape,
                    color = palette.cardSurface,
                    border = if (palette.isDark) BorderStroke(1.dp, Color(0x40424754)) else BorderStroke(1.dp, palette.hairline),
                    modifier = Modifier
                        .size(40.dp)
                        .testTag("home_settings_gear_icon")
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Filled.Settings,
                            contentDescription = "Settings",
                            tint = palette.textSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // 2. Hero Balance Card (#191B23, 24dp radius, header label + pill, split balance + inline sparkline)
        item(key = "home_balance_card") {
            FintechCard(contentPadding = 20.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenAlerts),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Total Balance",
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.textSecondary,
                            fontWeight = FontWeight.SemiBold
                        )
                        if (exnessMode.isConnected) {
                            val isPos = todayPnl >= 0.0
                            val deltaStr = "${if (isPos) "↗ +" else "↘ -"}$${String.format(Locale.US, "%,.2f", abs(todayPnl))} today"
                            SoftPillBadge(
                                text = deltaStr,
                                contentColor = if (isPos) (if (palette.isDark) Color(0xFFA7F3D0) else palette.emerald) else (if (palette.isDark) Color(0xFFFECACA) else palette.coral),
                                containerColor = if (isPos) palette.emeraldSoft else palette.coralSoft
                            )
                        } else {
                            SoftPillBadge(
                                text = "Connect Exness",
                                contentColor = if (palette.isDark) Color(0xFFFECACA) else palette.coral,
                                containerColor = palette.coralSoft
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.Bottom
                    ) {
                        if (exnessMode.isConnected) {
                            SplitCurrencyText(
                                amountUsd = account.equity,
                                wholeSizeSp = 32f,
                                decimalSizeSp = 20f,
                                wholeColor = palette.textPrimary,
                                decimalColor = palette.textSecondary
                            )
                        } else {
                            Text(
                                text = "--",
                                style = MaterialTheme.typography.displaySmall.copy(fontSize = 32.sp).tabular(),
                                fontWeight = FontWeight.Bold,
                                color = palette.textMuted
                            )
                        }
                        MiniSparkline(
                            values = balanceSpark,
                            lineColor = if (todayPnl >= 0.0) palette.emerald else palette.coral,
                            modifier = Modifier
                                .width(96.dp)
                                .height(28.dp)
                        )
                    }
                }
            }
        }

        // 3. 4 Quick Actions (Rounded 16dp squares w/ subtle border, Amber shield for Hedge)
        item(key = "home_quick_actions") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                QuickActionTile(
                    label = "Trade",
                    icon = Icons.Filled.SwapHoriz,
                    tint = palette.textPrimary,
                    bgColor = palette.cardSurface,
                    onClick = onOpenTrade,
                    testTag = "home_quick_trade"
                )
                QuickActionTile(
                    label = "Chart",
                    icon = Icons.Filled.CandlestickChart,
                    tint = palette.textPrimary,
                    bgColor = palette.cardSurface,
                    onClick = onOpenLiveChart,
                    testTag = "home_quick_chart"
                )
                QuickActionTile(
                    label = "Hedge",
                    icon = Icons.Filled.Shield,
                    tint = palette.amber,
                    bgColor = palette.cardSurface,
                    onClick = onOpenHedgeBot,
                    testTag = "home_quick_hedge"
                )
                QuickActionTile(
                    label = "Alerts",
                    icon = Icons.Filled.NotificationsNone,
                    tint = palette.textPrimary,
                    bgColor = palette.cardSurface,
                    onClick = onOpenAlerts,
                    testTag = "home_quick_alerts"
                )
            }
        }

        // 4. Active Hedge Pair Highlight (#1D2027 card w/ outline-variant/30 border & circular arrow)
        item(key = "home_hero_card") {
            if (activeBasket != null) {
                val pnlPos = activeBasket.netBasketPnlUsd >= 0.0
                val pnlColor = if (pnlPos) palette.emerald else palette.coral
                val buyVol = activeBasket.legs
                    .filter { it.direction.equals("BUY", ignoreCase = true) }
                    .sumOf { it.lotSize }
                val sellVol = activeBasket.legs
                    .filter { it.direction.equals("SELL", ignoreCase = true) }
                    .sumOf { it.lotSize }

                Surface(
                    onClick = onOpenOpenTrades,
                    shape = RoundedCornerShape(24.dp),
                    color = if (palette.isDark) Color(0xFF1D2027) else palette.heroNavyStart,
                    border = if (palette.isDark) BorderStroke(1.dp, Color(0x4D424754)) else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_active_hedge_hero")
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Shield,
                                    contentDescription = "Hedge pair",
                                    tint = palette.amber,
                                    modifier = Modifier.size(18.dp)
                                )
                                Text(
                                    text = "${activeBasket.symbol} Hedge",
                                    style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                                    fontWeight = FontWeight.SemiBold,
                                    color = if (palette.isDark) palette.textPrimary else Color.White
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = if (palette.isDark) Color(0xFF32353C) else Color.White.copy(alpha = 0.14f)
                            ) {
                                Text(
                                    text = "MT5 Hedge",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (palette.isDark) palette.textSecondary else Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = HedgeBotEngine.formatSignedUsd(activeBasket.netBasketPnlUsd),
                                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = 24.sp).tabular(),
                                    fontWeight = FontWeight.Bold,
                                    color = pnlColor
                                )
                                Text(
                                    text = "You BUY ${String.format(Locale.US, "%.2f", buyVol)} · Bot SELL ${String.format(Locale.US, "%.2f", sellVol)}",
                                    style = MaterialTheme.typography.bodySmall.tabular(),
                                    color = if (palette.isDark) palette.textSecondary else palette.heroInkSecondary
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = if (palette.isDark) palette.inputSurface else Color.White.copy(alpha = 0.16f),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = "Open basket",
                                        tint = if (palette.isDark) palette.textPrimary else Color.White,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            } else {
                val snap = state.marketSnapshot
                val priceStr = snap.currentPrice?.let { SmartAlertEngine.formatPrice(it) } ?: "--"
                Surface(
                    onClick = onOpenLiveChart,
                    shape = RoundedCornerShape(24.dp),
                    color = if (palette.isDark) Color(0xFF1D2027) else palette.heroNavyStart,
                    border = if (palette.isDark) BorderStroke(1.dp, Color(0x4D424754)) else null,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("home_chart_launcher_hero")
                ) {
                    Column(
                        modifier = Modifier.padding(20.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "${snap.symbol} · ${snap.timeframe.label}",
                                style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                                fontWeight = FontWeight.SemiBold,
                                color = if (palette.isDark) palette.textPrimary else palette.heroInkSecondary
                            )
                            Surface(
                                shape = CircleShape,
                                color = if (palette.isDark) Color(0xFF32353C) else Color.White.copy(alpha = 0.14f)
                            ) {
                                val exQuote = exnessTradingRepository?.quoteFor(snap.symbol)
                                val badgeText = when {
                                    exnessMode.isConnected && exQuote != null -> "Spread ${exQuote.spreadPoints} pts"
                                    exnessMode.isConnected -> exnessMode.badgeLabel
                                    else -> "Exness Offline"
                                }
                                Text(
                                    text = badgeText,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (palette.isDark) palette.textSecondary else Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Bottom
                        ) {
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = priceStr,
                                    style = MaterialTheme.typography.headlineMedium.copy(fontSize = 24.sp).tabular(),
                                    fontWeight = FontWeight.Bold,
                                    color = if (palette.isDark) palette.textPrimary else Color.White
                                )
                                Text(
                                    text = "Open Live Chart",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (palette.isDark) palette.royalBlue else Color(0xFF93C5FD)
                                )
                            }
                            Surface(
                                shape = CircleShape,
                                color = if (palette.isDark) palette.inputSurface else Color.White.copy(alpha = 0.16f),
                                modifier = Modifier.size(36.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                                        contentDescription = "Open Live Chart",
                                        tint = if (palette.isDark) palette.textPrimary else Color(0xFF93C5FD),
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 5. Recent Activity List
        item(key = "home_recent_header") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Recent",
                    style = MaterialTheme.typography.titleMedium.copy(fontSize = 17.sp),
                    fontWeight = FontWeight.SemiBold,
                    color = palette.textPrimary
                )
                Text(
                    text = "Insights",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = palette.royalBlue,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onOpenAlerts)
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        item(key = "home_recent_card") {
            if (recentRows.isEmpty()) {
                FintechCard(cornerRadius = 16.dp, contentPadding = 18.dp) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.CandlestickChart,
                            contentDescription = null,
                            tint = palette.textMuted,
                            modifier = Modifier.size(28.dp)
                        )
                        Text(
                            text = "No recent trades yet",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = palette.textPrimary
                        )
                        Text(
                            text = "Tap Trade to place an order or start a bot from Bots.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary
                        )
                    }
                }
            } else {
                FintechCard(cornerRadius = 16.dp, contentPadding = 4.dp) {
                    recentRows.forEachIndexed { idx, row ->
                        val isPos = row.pnlUsd >= 0.0
                        val icon = when {
                            row.symbol.contains("BTC", ignoreCase = true) -> Icons.Filled.CurrencyBitcoin
                            row.symbol.contains("XAU", ignoreCase = true) -> Icons.Filled.AttachMoney
                            isPos -> Icons.AutoMirrored.Filled.TrendingUp
                            else -> Icons.AutoMirrored.Filled.TrendingDown
                        }
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .heightIn(min = 58.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .clickable(onClick = onOpenOpenTrades)
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .size(40.dp)
                                        .clip(CircleShape)
                                        .background(palette.inputSurface)
                                ) {
                                    Icon(
                                        imageVector = icon,
                                        contentDescription = row.symbol,
                                        tint = palette.textPrimary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                }
                                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        text = row.symbol,
                                        style = MaterialTheme.typography.titleSmall.copy(fontSize = 15.sp),
                                        fontWeight = FontWeight.SemiBold,
                                        color = palette.textPrimary
                                    )
                                    Text(
                                        text = row.subtitle,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = palette.textSecondary
                                    )
                                }
                            }
                            Text(
                                text = HedgeBotEngine.formatSignedUsd(row.pnlUsd),
                                style = MaterialTheme.typography.labelLarge.copy(
                                    fontFamily = com.example.ui.theme.SourceCodeProFontFamily,
                                    fontWeight = FontWeight.Medium
                                ).tabular(),
                                color = if (isPos) palette.emerald else palette.coral
                            )
                        }
                        if (idx < recentRows.lastIndex) {
                            HorizontalDivider(
                                color = palette.hairline,
                                modifier = Modifier.padding(horizontal = 12.dp)
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun QuickActionTile(
    label: String,
    icon: ImageVector,
    tint: Color,
    bgColor: Color,
    onClick: () -> Unit,
    testTag: String
) {
    val palette = SideCandleTheme.palette
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .testTag(testTag)
    ) {
        Surface(
            shape = RoundedCornerShape(16.dp),
            color = bgColor,
            border = if (palette.isDark) BorderStroke(1.dp, Color(0x40424754)) else null,
            modifier = Modifier.size(50.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = tint,
                    modifier = Modifier.size(22.dp)
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            color = palette.textSecondary,
            maxLines = 1
        )
    }
}
