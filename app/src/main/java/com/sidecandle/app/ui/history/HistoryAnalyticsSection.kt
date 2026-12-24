package com.sidecandle.app.ui.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Analytics
import androidx.compose.material.icons.filled.PauseCircleOutline
import androidx.compose.material.icons.filled.SmartToy
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.sidecandle.app.analytics.PortfolioAnalyticsSummary
import com.sidecandle.app.analytics.StrategyBreakdownStat
import com.sidecandle.app.analytics.SymbolBreakdownStat
import com.sidecandle.app.ui.components.EmptyStateCard
import com.sidecandle.app.ui.components.StaggeredFadeSlideItem
import com.sidecandle.app.ui.components.TerminalCard
import com.sidecandle.app.ui.components.tabular
import java.util.Locale
import kotlin.math.abs

fun LazyListScope.historyAnalyticsItems(
    summary: PortfolioAnalyticsSummary,
    onJumpToAutoBots: () -> Unit
) {
    if (summary.strategyStats.isEmpty() && summary.symbolStats.isEmpty()) {
        item(key = "analytics_empty") {
            EmptyStateCard(
                icon = Icons.Filled.Analytics,
                title = "No closed-trade analytics yet",
                description = "Once trades close, this tab breaks down win rate, Net P&L, and Profit Factor by bot strategy and trading symbol.",
                accentColor = BullishEmerald
            )
        }
        return
    }

    item(key = "analytics_strategies_header") {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "Strategy & Bot Breakdown (${summary.strategyStats.size})",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    itemsIndexed(summary.strategyStats, key = { _, st -> "strat_stat_${st.strategyName}" }) { idx, stat ->
        StaggeredFadeSlideItem(index = idx, key = "strat_anim_${stat.strategyName}") {
            StrategyBreakdownCard(
                stat = stat,
                onPauseOrEditBot = onJumpToAutoBots
            )
        }
    }

    if (summary.symbolStats.isNotEmpty()) {
        item(key = "analytics_symbols_header") {
            Text(
                text = "Pair Breakdown (${summary.symbolStats.size})",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 6.dp)
            )
        }

        item(key = "analytics_symbols_card") {
            TerminalCard {
                summary.symbolStats.forEachIndexed { idx, pair ->
                    SymbolBreakdownRow(pair)
                    if (idx < summary.symbolStats.lastIndex) {
                        HorizontalDivider(color = Color.White.copy(alpha = 0.06f), thickness = 0.8.dp)
                    }
                }
            }
        }
    }
}

@Composable
private fun StrategyBreakdownCard(
    stat: StrategyBreakdownStat,
    onPauseOrEditBot: () -> Unit
) {
    val pnlColor = when {
        stat.netPnlUsd > 0.0 -> BullishEmerald
        stat.netPnlUsd < 0.0 -> BearishCrimson
        else -> MaterialTheme.colorScheme.onSurface
    }
    val pnlStr = if (stat.netPnlUsd >= 0.0) {
        String.format(Locale.US, "+$%.2f", stat.netPnlUsd)
    } else {
        String.format(Locale.US, "-$%.2f", abs(stat.netPnlUsd))
    }
    val winFraction = (stat.winRatePercent / 100.0).toFloat().coerceIn(0f, 1f)
    val barColor = if (stat.winRatePercent >= 50.0) BullishEmerald else BearishCrimson

    TerminalCard(
        borderColor = if (stat.isUnderperforming) GoldAmber.copy(alpha = 0.45f)
        else MaterialTheme.colorScheme.outlineVariant
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.weight(1f)
            ) {
                Icon(
                    imageVector = Icons.Filled.SmartToy,
                    contentDescription = null,
                    tint = if (stat.isUnderperforming) GoldAmber else DiagnosticCyan,
                    modifier = Modifier.size(18.dp)
                )
                Text(
                    text = stat.strategyName,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = pnlStr,
                style = MaterialTheme.typography.titleMedium.tabular(),
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = pnlColor
            )
        }

        // Mini progress bar for Win Rate
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Text(
                    text = "Win Rate ${String.format(Locale.US, "%.1f%%", stat.winRatePercent)}",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    color = barColor
                )
                Text(
                    text = "${stat.totalTrades} trades • PF ${String.format(Locale.US, "%.2f", stat.profitFactor)}",
                    style = MaterialTheme.typography.labelSmall.tabular(),
                    fontFamily = JetBrainsMonoFontFamily,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
                    .background(Color.White.copy(alpha = 0.08f))
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth(winFraction)
                        .fillMaxHeight()
                        .clip(CircleShape)
                        .background(barColor)
                )
            }
        }

        if (stat.isUnderperforming && !stat.strategyName.equals("Manual Trades", ignoreCase = true)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = "Underperforming — review rules or pause",
                    style = MaterialTheme.typography.labelSmall,
                    color = GoldAmber,
                    modifier = Modifier.weight(1f)
                )
                Spacer(modifier = Modifier.width(8.dp))
                OutlinedButton(
                    onClick = onPauseOrEditBot,
                    shape = CircleShape,
                    border = BorderStroke(0.9.dp, GoldAmber.copy(alpha = 0.6f)),
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
                    modifier = Modifier
                        .heightIn(min = 38.dp)
                        .testTag("analytics_manage_bot_${stat.strategyName}")
                ) {
                    Icon(
                        imageVector = Icons.Filled.PauseCircleOutline,
                        contentDescription = null,
                        tint = GoldAmber,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "Auto & Bots",
                        style = MaterialTheme.typography.labelSmall,
                        color = GoldAmber
                    )
                }
            }
        }
    }
}

@Composable
private fun SymbolBreakdownRow(stat: SymbolBreakdownStat) {
    val pnlColor = when {
        stat.netPnlUsd > 0.0 -> BullishEmerald
        stat.netPnlUsd < 0.0 -> BearishCrimson
        else -> MaterialTheme.colorScheme.onSurface
    }
    val pnlStr = if (stat.netPnlUsd >= 0.0) {
        String.format(Locale.US, "+$%.2f", stat.netPnlUsd)
    } else {
        String.format(Locale.US, "-$%.2f", abs(stat.netPnlUsd))
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = stat.symbol,
                style = MaterialTheme.typography.titleSmall,
                fontFamily = JetBrainsMonoFontFamily,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = "${stat.totalTrades} trades • ${String.format(Locale.US, "%.0f%%", stat.winRatePercent)} WR • PF ${String.format(Locale.US, "%.2f", stat.profitFactor)}",
                style = MaterialTheme.typography.labelSmall.tabular(),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            text = pnlStr,
            style = MaterialTheme.typography.titleSmall.tabular(),
            fontFamily = JetBrainsMonoFontFamily,
            fontWeight = FontWeight.Bold,
            color = pnlColor
        )
    }
}
