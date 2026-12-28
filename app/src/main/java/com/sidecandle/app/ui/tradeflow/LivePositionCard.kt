package com.sidecandle.app.ui.tradeflow

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Full-width Live Position Card matching the docked final state:
 * - Left: [CryptoIcon] (36.dp) with mini [ExnessBadge] (`EX`) overlay at bottom-right corner.
 * - Centre: Bold `"BTCUSDT · BUY 0.10"` and muted `"Entry: $97,973.00"`.
 * - Right: [PulsingLiveDot] + `"LIVE"` pill on top, and [AnimatedRollingNumber] P&L below,
 *   dynamically transitioning between emerald (`#00A86B`) and coral red (`#EF4444`).
 */
@Composable
fun LivePositionCard(
    position: LivePosition,
    modifier: Modifier = Modifier,
    onClick: () -> Unit = {}
) {
    val sideColor = if (position.side == TradeSide.BUY) {
        TradeFlowColors.EmeraldPrimary
    } else {
        TradeFlowColors.CoralLoss
    }

    val pnlColor by animateColorAsState(
        targetValue = if (position.isProfit) TradeFlowColors.EmeraldPrimary else TradeFlowColors.CoralLoss,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow),
        label = "pnl_color_transition"
    )

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = TradeFlowColors.SurfaceCard,
        border = BorderStroke(1.dp, TradeFlowColors.BorderLight),
        shadowElevation = 4.dp,
        modifier = modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 14.dp)
        ) {
            // Left: Asset logo + mini Exness EX badge overlay at bottom-right
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier.size(40.dp)
            ) {
                CryptoIcon(symbol = position.symbol, size = 34.dp)
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 2.dp, y = 2.dp)
                        .border(1.5.dp, Color.White, RoundedCornerShape(5.dp))
                        .background(Color.White, RoundedCornerShape(5.dp))
                ) {
                    ExnessBadge(size = 16.dp, cornerRadius = 4.dp)
                }
            }

            // Centre: Instrument + side + lots and entry price
            Column(
                verticalArrangement = Arrangement.spacedBy(3.dp),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    Text(
                        text = "${position.symbol} ·",
                        color = TradeFlowColors.TextPrimary,
                        fontSize = 14.sp,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${position.side.label} ${position.formattedVolume}",
                        style = TextStyle(
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            color = sideColor
                        ).tabularNums(),
                        maxLines = 1
                    )
                }
                Text(
                    text = "Entry: ${position.formattedEntryPrice}",
                    style = TextStyle(
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium,
                        color = TradeFlowColors.TextSecondary
                    ).tabularNums(),
                    maxLines = 1
                )
            }

            // Right: LIVE pill + rolling P&L odometer
            Column(
                horizontalAlignment = Alignment.End,
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                PulsingLiveDot(label = "LIVE", showPill = true)
                Spacer(modifier = Modifier.height(1.dp))
                AnimatedRollingNumber(
                    value = position.formattedPnl,
                    style = TextStyle(
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = pnlColor
                )
            }
        }
    }
}
