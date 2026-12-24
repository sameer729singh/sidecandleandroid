package com.sidecandle.app.ui.customstrategy

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.Security
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.TerminalSurfaceElevated

@Composable
fun StrategyDocsDialog(
    onDismiss: () -> Unit
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .heightIn(max = 680.dp)
        ) {
            Column(
                modifier = Modifier.padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MenuBook,
                            contentDescription = "Strategy scripting documentation",
                            tint = DiagnosticCyan
                        )
                        Text(
                            text = "Strategy Scripting API Docs",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(
                        onClick = onDismiss,
                        modifier = Modifier.testTag("close_strategy_docs_button")
                    ) {
                        Icon(imageVector = Icons.Filled.Close, contentDescription = "Close documentation")
                    }
                }

                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                Column(
                    modifier = Modifier
                        .weight(1f, fill = false)
                        .verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    DocSectionCard(
                        title = "1. MT5-Style Bot Class API (Recommended)",
                        accent = BullishEmerald,
                        body = """
import math

class MyBot(Bot):
    def on_init(self):
        self.set_param("lot", 0.05)
        self.log("Bot started on " + self.symbol)

    def on_tick(self, tick):
        # Called on live price ticks: tick["bid"], tick["ask"], tick["spread_points"]
        pass

    def on_bar(self, bar):
        candles = self.get_candles(self.symbol, self.timeframe, 120)
        fast = self.indicators.ema(candles, 20)
        slow = self.indicators.ema(candles, 50)
        atr = self.indicators.atr(candles, 14)
        if self.indicators.crossover(fast, slow) and len(self.positions()) == 0:
            self.buy(self.symbol, lot=self.lot, sl=bar["close"] - atr[-1] * 1.5, tp=bar["close"] + atr[-1] * 3.0)

    def on_stop(self):
        self.log("Bot stopped")
                        """.trimIndent(),
                        isCode = true
                    )

                    DocSectionCard(
                        title = "2. MT5 Bot Helpers & Indicators",
                        accent = DiagnosticCyan,
                        body = """
• Market: self.symbol_info(sym), self.get_candles(sym, tf, count), self.get_tick(sym)
• Indicators: self.indicators.ema / sma / rsi / macd / atr / bollinger / crossover / crossunder
• Orders: self.buy(sym, lot, sl, tp), self.sell(...), self.close(position_id), self.close_all()
• State: self.positions(sym?), self.orders(sym?), self.account() -> balance, equity, margin, free_margin
• Utils: self.log(msg), self.set_param(name, val), self.get_param(name, default), import math
                        """.trimIndent(),
                        isCode = false
                    )

                    DocSectionCard(
                        title = "3. Legacy Function Mode (Python-Style Strategy API)",
                        accent = BullishEmerald,
                        body = """
def strategy(data):
    ema50 = EMA(data.close, 50)
    ema200 = EMA(data.close, 200)
    if ema50[-1] > ema200[-1]:
        return {"signal": "BUY", "reason": "EMA 50 > EMA 200"}
    return {"signal": "WAIT", "reason": "No setup"}
                        """.trimIndent(),
                        isCode = true
                    )

                    DocSectionCard(
                        title = "4. Pine Script v5 Compatibility Mode",
                        accent = GoldAmber,
                        body = """
Supported:
• indicator() / strategy() / input.int/float/bool/string
• ta.ema, ta.sma, ta.rsi, ta.macd, ta.atr, ta.highest, ta.lowest, ta.crossover, ta.crossunder
• open/high/low/close/volume with [1] history indexing
• strategy.entry("Long", strategy.long / strategy.short), alertcondition(), longCondition / shortCondition

Explicitly Flagged as Unsupported:
• request.security(), varip, matrix.*, map.*, table.*, polyline.*, line/label/box.new
                        """.trimIndent(),
                        isCode = false
                    )

                    Surface(
                        shape = MaterialTheme.shapes.medium,
                        color = TerminalSurfaceElevated,
                        border = BorderStroke(1.dp, BearishCrimson.copy(alpha = 0.4f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(12.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    imageVector = Icons.Filled.Security,
                                    contentDescription = null,
                                    tint = BearishCrimson
                                )
                                Text(
                                    text = "5. Isolated Sandbox & Engine Risk Firewall",
                                    style = MaterialTheme.typography.titleSmall,
                                    color = BearishCrimson
                                )
                            }
                            Text(
                                text = "• Runs strictly inside an isolated process (:strategy_sandbox) — one bot crashing never affects other bots or the UI.\n" +
                                    "• Allow-list only: import math. Blocks os, sys, subprocess, socket, open, eval, exec, file & network access.\n" +
                                    "• Hard limits: instruction budget, recursion <= 16, timeout <= 1.5s. Infinite loops auto-stop the bot.\n" +
                                    "• Engine Risk Firewall enforces Max Lot, Max Open Trades, Max Daily Loss (auto-stop), Require Stop Loss, Spread & Margin checks before every order.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DocSectionCard(
    title: String,
    accent: androidx.compose.ui.graphics.Color,
    body: String,
    isCode: Boolean
) {
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = TerminalSurfaceElevated,
        border = BorderStroke(1.dp, accent.copy(alpha = 0.35f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = accent,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = body,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = if (isCode) JetBrainsMonoFontFamily else MaterialTheme.typography.bodySmall.fontFamily,
                color = MaterialTheme.colorScheme.onSurface
            )
        }
    }
}
