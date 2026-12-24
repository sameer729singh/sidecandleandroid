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
            exnessTradingRepository.computeTodayDealsPnl() + (exnessState?.accountState?.unrealizedPnlDouble ?: 0.0)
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
                    subtitle = "Hedge Basket",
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
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 112.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        // 1. Top Greeting Bar (Avatar -> Settings, Mode Pill, Search -> Live Chart, Bell -> Alerts)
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
                        .padding(vertical = 4.dp)
                        .testTag("home_profile_settings_button")
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(46.dp)
                            .clip(CircleShape)
                            .background(
                                Brush.linearGradient(listOf(palette.royalBlue, palette.softPurple))
                            )
                    ) {
                        Text(
                            text = initials,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color.White
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = displayName,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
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

                IconButton(
                    onClick = onOpenSettings,
                    modifier = Modifier.testTag("home_settings_gear_icon")
                ) {
                    Icon(
                        imageVector = Icons.Filled.Settings,
                        contentDescription = "Settings",
                        tint = palette.textSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
        }

        // 2. V3.0 Borderless Balance Card (Split-weight currency + inline sparkline)
        item(key = "home_balance_card") {
            FintechCard(contentPadding = 18.dp) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(onClick = onOpenAlerts),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(
                            text = "Balance",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.textSecondary,
                            fontWeight = FontWeight.Medium
                        )
                        if (exnessMode.isConnected) {
                            SplitCurrencyText(
                                amountUsd = account.equity,
                                wholeSizeSp = 32f,
                                decimalSizeSp = 18f,
                                wholeColor = palette.textPrimary,
                                decimalColor = palette.textMuted
                            )
                            val isPos = todayPnl >= 0.0
                            val deltaStr = "${if (isPos) "↗ +" else "↘ -"}$${String.format(Locale.US, "%,.2f", abs(todayPnl))} today"
                            SoftPillBadge(
                                text = deltaStr,
                                contentColor = if (isPos) palette.emerald else palette.coral,
                                containerColor = if (isPos) palette.emeraldSoft else palette.coralSoft
                            )
                        } else {
                            Text(
                                text = "--",
                                style = MaterialTheme.typography.displaySmall.copy(fontSize = 32.sp).tabular(),
                                fontWeight = FontWeight.Bold,
                                color = palette.textMuted
                            )
                            SoftPillBadge(
                                text = "Connect Exness in Settings",
                                contentColor = palette.coral,
                                containerColor = palette.coralSoft
                            )
                        }
                    }
                    MiniSparkline(
                        values = balanceSpark,
                        lineColor = if (todayPnl >= 0.0) palette.emerald else palette.coral,
                        modifier = Modifier
                            .width(88.dp)
                            .height(44.dp)
                            .padding(start = 8.dp)
                    )
                }
            }
        }

        // 3. 4 Soft Tonal Circular Quick Actions (Trade, Chart, Hedge, Alerts)
        item(key = "home_quick_actions") {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                QuickActionCircle(
                    label = "Trade",
                    icon = Icons.Filled.SwapHoriz,
                    tint = palette.textPrimary,
                    bgColor = palette.inputSurface,
                    onClick = onOpenTrade,
                    testTag = "home_quick_trade"
                )
                QuickActionCircle(
                    label = "Chart",
                    icon = Icons.Filled.CandlestickChart,
                    tint = palette.textPrimary,
                    bgColor = palette.inputSurface,
                    onClick = onOpenLiveChart,
                    testTag = "home_quick_chart"
                )
                QuickActionCircle(
                    label = "Hedge",
                    icon = Icons.Filled.Shield,
                    tint = palette.textPrimary,
                    bgColor = palette.inputSurface,
                    onClick = onOpenHedgeBot,
                    testTag = "home_quick_hedge"
                )
                QuickActionCircle(
                    label = "Alerts",
                    icon = Icons.Filled.NotificationsNone,
                    tint = palette.textPrimary,
                    bgColor = palette.inputSurface,
                    onClick = onOpenAlerts,
                    testTag = "home_quick_alerts"
                )
            }
        }

        // 4. Signature Midnight Navy Hero Card (Active Hedge Pair or Live Chart Launcher)
        item(key = "home_hero_card") {
            if (activeBasket != null) {
                val pnlPos = activeBasket.netBasketPnlUsd >= 0.0
                val pnlColor = if (pnlPos) Color(0xFF34D399) else Color(0xFFF87171)
                val buyVol = activeBasket.legs
                    .filter { it.direction.equals("BUY", ignoreCase = true) }
                    .sumOf { it.lotSize }
                val sellVol = activeBasket.legs
                    .filter { it.direction.equals("SELL", ignoreCase = true) }
                    .sumOf { it.lotSize }

                MidnightNavyHeroCard(
                    onClick = onOpenOpenTrades,
                    modifier = Modifier.testTag("home_active_hedge_hero")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Active Hedge Pair · ${activeBasket.symbol}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            color = palette.heroInkSecondary
                        )
                        Surface(
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.14f)
                        ) {
                            Text(
                                text = "MT5 Hedge Mode",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Text(
                        text = HedgeBotEngine.formatSignedUsd(activeBasket.netBasketPnlUsd),
                        style = MaterialTheme.typography.displaySmall.copy(fontSize = 30.sp).tabular(),
                        fontWeight = FontWeight.Bold,
                        color = pnlColor
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "You BUY ${String.format(Locale.US, "%.2f", buyVol)} · Bot SELL ${String.format(Locale.US, "%.2f", sellVol)}",
                            style = MaterialTheme.typography.bodySmall.tabular(),
                            color = palette.heroInkSecondary
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Open basket",
                            tint = Color.White,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            } else {
                val snap = state.marketSnapshot
                val priceStr = snap.currentPrice?.let { SmartAlertEngine.formatPrice(it) } ?: "--"
                MidnightNavyHeroCard(
                    onClick = onOpenLiveChart,
                    modifier = Modifier.testTag("home_chart_launcher_hero")
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${snap.symbol} · ${snap.timeframe.label}",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.Medium,
                            color = palette.heroInkSecondary
                        )
                        Surface(
                            shape = CircleShape,
                            color = Color.White.copy(alpha = 0.14f)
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
                                color = Color.White,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }

                    Text(
                        text = priceStr,
                        style = MaterialTheme.typography.displaySmall.copy(fontSize = 30.sp).tabular(),
                        fontWeight = FontWeight.Bold,
                        color = Color.White
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Open Live Chart",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = Color(0xFF93C5FD)
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Open Live Chart",
                            tint = Color(0xFF93C5FD),
                            modifier = Modifier.size(18.dp)
                        )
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
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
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
                        .padding(horizontal = 8.dp, vertical = 6.dp)
                )
            }
        }

        item(key = "home_recent_card") {
            if (recentRows.isEmpty()) {
                FintechCard(contentPadding = 18.dp) {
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
                FintechCard(contentPadding = 6.dp) {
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
                                .clip(RoundedCornerShape(14.dp))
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
                                Column {
                                    Text(
                                        text = row.symbol,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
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
                                style = MaterialTheme.typography.titleSmall.tabular(),
                                fontWeight = FontWeight.Bold,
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
private fun QuickActionCircle(
    label: String,
    icon: ImageVector,
    tint: Color,
    bgColor: Color,
    onClick: () -> Unit,
    testTag: String
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = Modifier
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 4.dp)
            .testTag(testTag)
    ) {
        Surface(
            shape = CircleShape,
            color = bgColor,
            modifier = Modifier.size(54.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = icon,
                    contentDescription = label,
                    tint = tint,
                    modifier = Modifier.size(24.dp)
                )
            }
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
            color = SideCandleTheme.palette.textPrimary,
            maxLines = 1
        )
    }
}
