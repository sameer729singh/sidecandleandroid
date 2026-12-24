package com.sidecandle.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.SourceCodeProFontFamily
import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.db.MarketInstrumentEntity
import java.util.Locale

/**
 * Compact horizontal Live Watchlist Ticker Strip surfacing pinned favorite instruments first,
 * with live price, 24h % change, active highlight, and a button to open the full searchable Watchlist.
 */
@Composable
fun LiveWatchlistStrip(
    instruments: List<MarketInstrumentEntity>,
    activeSymbol: String,
    onSelectSymbol: (String) -> Unit,
    onOpenFullWatchlist: () -> Unit,
    modifier: Modifier = Modifier,
    testTagPrefix: String = "watchlist"
) {
    val ordered = remember(instruments) {
        instruments.sortedWith(
            compareByDescending<MarketInstrumentEntity> { it.isFavorite }
                .thenBy { it.symbol }
        )
    }

    Row(
        modifier = modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        LazyRow(
            modifier = Modifier.weight(1f),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 2.dp)
        ) {
            items(ordered, key = { "${testTagPrefix}_${it.symbol}" }) { inst ->
                val selected = inst.symbol.equals(activeSymbol, ignoreCase = true)
                val pct = inst.changePercent24h
                val pctColor = when {
                    pct == null -> MaterialTheme.colorScheme.onSurfaceVariant
                    pct >= 0.0 -> BullishEmerald
                    else -> BearishCrimson
                }
                Surface(
                    shape = CircleShape,
                    color = if (selected) BullishEmerald.copy(alpha = 0.08f) else MaterialTheme.colorScheme.surfaceContainer,
                    border = BorderStroke(
                        width = if (selected) 1.2.dp else 0.9.dp,
                        color = if (selected) BullishEmerald else MaterialTheme.colorScheme.outlineVariant
                    ),
                    modifier = Modifier
                        .heightIn(min = 42.dp)
                        .clip(CircleShape)
                        .clickable { onSelectSymbol(inst.symbol) }
                        .testTag("${testTagPrefix}_chip_${inst.symbol}")
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(7.dp)
                    ) {
                        if (inst.isFavorite && !selected) {
                            Icon(
                                imageVector = Icons.Filled.Star,
                                contentDescription = "Favorite",
                                tint = GoldAmber,
                                modifier = Modifier.size(12.dp)
                            )
                        }
                        Text(
                            text = inst.symbol,
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                            color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                        inst.lastPrice?.let { price ->
                            Text(
                                text = SmartAlertEngine.formatPrice(price),
                                style = MaterialTheme.typography.labelMedium,
                                fontFamily = SourceCodeProFontFamily,
                                color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1
                            )
                        }
                        if (selected) {
                            pct?.let { change ->
                                Text(
                                    text = String.format(Locale.US, "%+.2f%%", change),
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = SourceCodeProFontFamily,
                                    fontWeight = FontWeight.SemiBold,
                                    color = pctColor,
                                    maxLines = 1
                                )
                            }
                        }
                    }
                }
            }
        }

        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainer,
            border = BorderStroke(0.9.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .size(48.dp)
                .clip(CircleShape)
                .clickable(onClick = onOpenFullWatchlist)
                .testTag("${testTagPrefix}_manage_button")
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center
            ) {
                Icon(
                    imageVector = Icons.Filled.Tune,
                    contentDescription = "Manage watchlist",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }
    }
}

/**
 * Searchable Watchlist dialog for pinning/unpinning favorite markets and switching instantly.
 */
@Composable
fun WatchlistPickerDialog(
    instruments: List<MarketInstrumentEntity>,
    activeSymbol: String,
    onSelectSymbol: (String) -> Unit,
    onToggleFavorite: (symbol: String, isFavorite: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    val filtered = remember(instruments, query) {
        val q = query.trim()
        instruments
            .filter {
                q.isEmpty() ||
                    it.symbol.contains(q, ignoreCase = true) ||
                    it.displayName.contains(q, ignoreCase = true) ||
                    it.assetClass.contains(q, ignoreCase = true)
            }
            .sortedWith(
                compareByDescending<MarketInstrumentEntity> { it.isFavorite }
                    .thenBy { it.symbol }
            )
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Live Watchlist", style = MaterialTheme.typography.titleLarge)
                Text(
                    text = "${instruments.count { it.isFavorite }} pinned",
                    style = MaterialTheme.typography.labelMedium,
                    color = GoldAmber
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text("Search XAUUSD, BTCUSDT, Forex...") },
                    leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    trailingIcon = if (query.isNotBlank()) {
                        {
                            IconButton(onClick = { query = "" }) {
                                Icon(Icons.Filled.Close, contentDescription = "Clear search", modifier = Modifier.size(16.dp))
                            }
                        }
                    } else null,
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("watchlist_search_input")
                )

                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 340.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    items(filtered, key = { "dialog_${it.symbol}" }) { inst ->
                        val isActive = inst.symbol.equals(activeSymbol, ignoreCase = true)
                        val pct = inst.changePercent24h
                        val pctColor = when {
                            pct == null -> MaterialTheme.colorScheme.onSurfaceVariant
                            pct >= 0.0 -> BullishEmerald
                            else -> BearishCrimson
                        }
                        Surface(
                            shape = RoundedCornerShape(14.dp),
                            color = if (isActive) BullishEmerald.copy(alpha = 0.12f) else MaterialTheme.colorScheme.surfaceContainerHigh,
                            border = BorderStroke(
                                0.8.dp,
                                if (isActive) BullishEmerald.copy(alpha = 0.6f) else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    onSelectSymbol(inst.symbol)
                                    onDismiss()
                                }
                                .testTag("watchlist_row_${inst.symbol}")
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 6.dp, top = 6.dp, end = 12.dp, bottom = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    IconButton(
                                        onClick = { onToggleFavorite(inst.symbol, !inst.isFavorite) },
                                        modifier = Modifier
                                            .size(48.dp)
                                            .testTag("watchlist_star_${inst.symbol}")
                                    ) {
                                        Icon(
                                            imageVector = if (inst.isFavorite) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                            contentDescription = if (inst.isFavorite) "Remove favorite" else "Add favorite",
                                            tint = if (inst.isFavorite) GoldAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                                            modifier = Modifier.size(20.dp)
                                        )
                                    }
                                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                                        Text(
                                            text = inst.symbol,
                                            style = MaterialTheme.typography.titleSmall,
                                            fontWeight = FontWeight.Bold,
                                            maxLines = 1
                                        )
                                        Text(
                                            text = inst.displayName,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }

                                Column(horizontalAlignment = Alignment.End) {
                                    Text(
                                        text = inst.lastPrice?.let { SmartAlertEngine.formatPrice(it) } ?: "--",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontFamily = SourceCodeProFontFamily,
                                        fontWeight = FontWeight.SemiBold
                                    )
                                    pct?.let { change ->
                                        Text(
                                            text = String.format(Locale.US, "%+.2f%%", change),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontFamily = SourceCodeProFontFamily,
                                            color = pctColor
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Done")
            }
        }
    )
}
