package com.sidecandle.app.ui.chart

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.WarningAmber
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BearishCrimsonContainer
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import com.example.ui.theme.DiagnosticCyan
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.GoldAmberContainer
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.OnBullishEmerald
import com.sidecandle.app.alerts.SmartAlertEngine
import com.sidecandle.app.data.prefs.ChartWorkspacePreferences
import com.sidecandle.app.db.ChartDrawingEntity
import com.sidecandle.app.db.MarketInstrumentEntity
import com.sidecandle.app.marketdata.ChartDrawingType
import com.sidecandle.app.ui.components.StatusBadge
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WatchlistPickerSheet(
    instruments: List<MarketInstrumentEntity>,
    selectedSymbol: String,
    onSelectSymbol: (String) -> Unit,
    onToggleFavorite: (String, Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var query by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf("All") }

    val categories = listOf("All", "Favorites", "Metals", "Forex", "Crypto", "Indices", "Energy")

    val filtered = remember(instruments, query, selectedCategory) {
        val q = query.trim().lowercase(Locale.US)
        instruments.filter { inst ->
            val catOk = when (selectedCategory) {
                "All" -> true
                "Favorites" -> inst.isFavorite
                else -> inst.assetClass.equals(selectedCategory, ignoreCase = true)
            }
            val qOk = q.isBlank() ||
                inst.symbol.lowercase(Locale.US).contains(q) ||
                inst.displayName.lowercase(Locale.US).contains(q)
            catOk && qOk
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Market Watchlist",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Live zero-key quotes • Tap any symbol to load chart",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(Icons.Filled.Close, contentDescription = "Close watchlist")
                }
            }

            OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                placeholder = { Text("Search XAUUSD, EURUSD, BTCUSDT, NIFTY...") },
                leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                singleLine = true,
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("watchlist_search_input")
            )

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                categories.forEach { cat ->
                    val selected = selectedCategory == cat
                    FilterChip(
                        selected = selected,
                        onClick = { selectedCategory = cat },
                        label = { Text(cat) },
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = BullishEmeraldContainer,
                            selectedLabelColor = BullishEmerald
                        ),
                        modifier = Modifier.testTag("watchlist_cat_${cat.lowercase(Locale.US)}")
                    )
                }
            }

            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 420.dp),
                contentPadding = PaddingValues(vertical = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(filtered, key = { it.symbol }) { inst ->
                    val isSelected = inst.symbol.equals(selectedSymbol, ignoreCase = true)
                    val change = inst.changePercent24h
                    val changeColor = when {
                        change == null -> MaterialTheme.colorScheme.onSurfaceVariant
                        change >= 0.0 -> BullishEmerald
                        else -> BearishCrimson
                    }
                    Surface(
                        color = if (isSelected) BullishEmeraldContainer.copy(alpha = 0.45f)
                        else MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) BullishEmerald else MaterialTheme.colorScheme.outlineVariant
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clickable {
                                onSelectSymbol(inst.symbol)
                                onDismiss()
                            }
                            .testTag("watchlist_item_${inst.symbol.lowercase(Locale.US)}")
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                IconButton(
                                    onClick = { onToggleFavorite(inst.symbol, !inst.isFavorite) },
                                    modifier = Modifier
                                        .size(48.dp)
                                        .testTag("watchlist_fav_${inst.symbol.lowercase(Locale.US)}")
                                ) {
                                    Icon(
                                        imageVector = if (inst.isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
                                        contentDescription = if (inst.isFavorite) "Remove favorite" else "Add favorite",
                                        tint = if (inst.isFavorite) GoldAmber else MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Column {
                                    Row(
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = inst.symbol,
                                            style = MaterialTheme.typography.titleMedium,
                                            fontFamily = JetBrainsMonoFontFamily,
                                            fontWeight = FontWeight.Bold
                                        )
                                        if (inst.symbol.equals("NIFTY", ignoreCase = true)) {
                                            StatusBadge(
                                                label = "Analysis",
                                                containerColor = GoldAmberContainer,
                                                contentColor = GoldAmber
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${inst.displayName} • ${inst.assetClass}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = inst.lastPrice?.let { SmartAlertEngine.formatPrice(it) } ?: "--",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontWeight = FontWeight.SemiBold
                                )
                                Text(
                                    text = change?.let { String.format(Locale.US, "%+.2f%%", it) } ?: inst.providerId,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = changeColor
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun IndicatorsConfigSheet(
    prefs: ChartWorkspacePreferences,
    onUpdatePrefs: ((ChartWorkspacePreferences) -> ChartWorkspacePreferences) -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var smaPeriodText by remember(prefs.smaPeriod) { mutableStateOf(prefs.smaPeriod.toString()) }
    var rsiPeriodText by remember(prefs.rsiPeriod) { mutableStateOf(prefs.rsiPeriod.toString()) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Technical Indicators",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Real mathematical overlays synced with strategy evaluation",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Close indicators")
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Moving Averages", style = MaterialTheme.typography.labelLarge, color = DiagnosticCyan)

            IndicatorToggleRow(
                title = "EMA 9",
                subtitle = "Fast momentum EMA (Cyan) • Used in Strategy A & D",
                checked = prefs.showEma9,
                onCheckedChange = { v -> onUpdatePrefs { it.copy(showEma9 = v) } },
                testTag = "ind_toggle_ema9"
            )
            IndicatorToggleRow(
                title = "EMA 21",
                subtitle = "Swing trend EMA (Amber) • Used in Strategy A & D",
                checked = prefs.showEma21,
                onCheckedChange = { v -> onUpdatePrefs { it.copy(showEma21 = v) } },
                testTag = "ind_toggle_ema21"
            )
            IndicatorToggleRow(
                title = "EMA 50",
                subtitle = "Medium-term structure EMA (Violet)",
                checked = prefs.showEma50,
                onCheckedChange = { v -> onUpdatePrefs { it.copy(showEma50 = v) } },
                testTag = "ind_toggle_ema50"
            )
            IndicatorToggleRow(
                title = "EMA 200",
                subtitle = "Macro trend baseline EMA (Rose)",
                checked = prefs.showEma200,
                onCheckedChange = { v -> onUpdatePrefs { it.copy(showEma200 = v) } },
                testTag = "ind_toggle_ema200"
            )
            IndicatorToggleRow(
                title = "SMA (${prefs.smaPeriod})",
                subtitle = "Simple Moving Average overlay",
                checked = prefs.showSma,
                onCheckedChange = { v -> onUpdatePrefs { it.copy(showSma = v) } },
                testTag = "ind_toggle_sma"
            )
            if (prefs.showSma) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = smaPeriodText,
                        onValueChange = {
                            smaPeriodText = it
                            it.toIntOrNull()?.takeIf { p -> p in 2..300 }?.let { valid ->
                                onUpdatePrefs { cur -> cur.copy(smaPeriod = valid) }
                            }
                        },
                        label = { Text("SMA Period (2–300)") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Oscillators & Volatility", style = MaterialTheme.typography.labelLarge, color = DiagnosticCyan)

            IndicatorToggleRow(
                title = "RSI (${prefs.rsiPeriod}) — Synchronized Lower Pane",
                subtitle = "Wilder RSI with 70/30 levels • Used in Strategy B & D",
                checked = prefs.showRsi,
                onCheckedChange = { v -> onUpdatePrefs { it.copy(showRsi = v) } },
                testTag = "ind_toggle_rsi"
            )
            if (prefs.showRsi) {
                OutlinedTextField(
                    value = rsiPeriodText,
                    onValueChange = {
                        rsiPeriodText = it
                        it.toIntOrNull()?.takeIf { p -> p in 2..100 }?.let { valid ->
                            onUpdatePrefs { cur -> cur.copy(rsiPeriod = valid) }
                        }
                    },
                    label = { Text("RSI Period (2–100)") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
            }
            IndicatorToggleRow(
                title = "MACD (12, 26, 9)",
                subtitle = "MACD line, signal line, and momentum histogram",
                checked = prefs.showMacd,
                onCheckedChange = { v -> onUpdatePrefs { it.copy(showMacd = v) } },
                testTag = "ind_toggle_macd"
            )
            IndicatorToggleRow(
                title = "Bollinger Bands (${prefs.bollingerPeriod}, 2σ)",
                subtitle = "Upper and lower volatility envelope",
                checked = prefs.showBollinger,
                onCheckedChange = { v -> onUpdatePrefs { it.copy(showBollinger = v) } },
                testTag = "ind_toggle_bb"
            )
            IndicatorToggleRow(
                title = "ATR (${prefs.atrPeriod})",
                subtitle = "Average True Range volatility readout",
                checked = prefs.showAtr,
                onCheckedChange = { v -> onUpdatePrefs { it.copy(showAtr = v) } },
                testTag = "ind_toggle_atr"
            )
            IndicatorToggleRow(
                title = "VWAP",
                subtitle = "Volume Weighted Average Price",
                checked = prefs.showVwap,
                onCheckedChange = { v -> onUpdatePrefs { it.copy(showVwap = v) } },
                testTag = "ind_toggle_vwap"
            )

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Text("Key Price Levels", style = MaterialTheme.typography.labelLarge, color = DiagnosticCyan)

            IndicatorToggleRow(
                title = "Previous Day High / Low (PDH & PDL)",
                subtitle = "Prior UTC day high/low breakout levels • Used in Strategy C",
                checked = prefs.showPdhPdl,
                onCheckedChange = { v -> onUpdatePrefs { it.copy(showPdhPdl = v) } },
                testTag = "ind_toggle_pdh_pdl"
            )
            IndicatorToggleRow(
                title = "Auto Support & Resistance",
                subtitle = "Swing pivot zones detected from verified chart candles",
                checked = prefs.showSupportResistance,
                onCheckedChange = { v -> onUpdatePrefs { it.copy(showSupportResistance = v) } },
                testTag = "ind_toggle_sr"
            )
        }
    }
}

@Composable
private fun IndicatorToggleRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    testTag: String
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f).padding(end = 12.dp)) {
            Text(text = title, style = MaterialTheme.typography.titleSmall)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = Modifier.testTag(testTag)
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DrawingsToolSheet(
    symbol: String,
    currentPrice: Double?,
    drawings: List<ChartDrawingEntity>,
    onAddDrawing: (type: ChartDrawingType, startPrice: Double, endPrice: Double?, label: String, colorHex: String) -> Unit,
    onDeleteDrawing: (Long) -> Unit,
    onClearAllForSymbol: () -> Unit,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedType by remember { mutableStateOf(ChartDrawingType.HORIZONTAL_LINE) }
    var priceText by remember(currentPrice) {
        mutableStateOf(currentPrice?.let { SmartAlertEngine.formatPrice(it) } ?: "")
    }
    var secondPriceText by remember { mutableStateOf("") }
    var labelText by remember { mutableStateOf("") }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    val symbolDrawings = remember(drawings, symbol) {
        drawings.filter { it.symbol.equals(symbol, ignoreCase = true) }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 18.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Chart Drawings — $symbol",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "Persist horizontal levels, S&R zones, trendlines & Fibonacci levels",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Filled.Close, contentDescription = "Close drawings")
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                ChartDrawingType.entries.forEach { dtype ->
                    FilterChip(
                        selected = selectedType == dtype,
                        onClick = { selectedType = dtype },
                        label = { Text(dtype.label) },
                        modifier = Modifier.testTag("drawing_type_${dtype.name.lowercase(Locale.US)}")
                    )
                }
            }

            val needsSecondPrice = selectedType == ChartDrawingType.TRENDLINE ||
                selectedType == ChartDrawingType.RECTANGLE ||
                selectedType == ChartDrawingType.FIB_RETRACEMENT

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = priceText,
                    onValueChange = { priceText = it },
                    label = { Text(if (needsSecondPrice) "Start / High Price" else "Level Price") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.weight(1f)
                )
                if (needsSecondPrice) {
                    OutlinedTextField(
                        value = secondPriceText,
                        onValueChange = { secondPriceText = it },
                        label = { Text("End / Low Price") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        modifier = Modifier.weight(1f)
                    )
                }
            }

            OutlinedTextField(
                value = labelText,
                onValueChange = { labelText = it },
                label = { Text("Optional Label (e.g., Supply Zone)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )

            errorMsg?.let { err ->
                Text(err, style = MaterialTheme.typography.bodySmall, color = BearishCrimson)
            }

            Button(
                onClick = {
                    val p1 = priceText.trim().toDoubleOrNull()
                    val p2 = if (needsSecondPrice) secondPriceText.trim().toDoubleOrNull() else null
                    when {
                        p1 == null || p1 <= 0.0 -> errorMsg = "Enter a valid positive price."
                        needsSecondPrice && (p2 == null || p2 <= 0.0) -> errorMsg = "Enter a valid second price."
                        else -> {
                            errorMsg = null
                            val color = when (selectedType) {
                                ChartDrawingType.SUPPORT_ZONE -> "#10B981"
                                ChartDrawingType.RESISTANCE_ZONE -> "#EF4444"
                                ChartDrawingType.FIB_RETRACEMENT -> "#F59E0B"
                                else -> "#38BDF8"
                            }
                            val finalLabel = labelText.trim().ifBlank { selectedType.label }
                            onAddDrawing(selectedType, p1, p2, finalLabel, color)
                            labelText = ""
                        }
                    }
                },
                shape = CircleShape,
                colors = ButtonDefaults.buttonColors(
                    containerColor = BullishEmerald,
                    contentColor = OnBullishEmerald
                ),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .testTag("add_chart_drawing_button")
            ) {
                Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(modifier = Modifier.width(6.dp))
                Text("Add ${selectedType.label}", fontWeight = FontWeight.Bold)
            }

            if (symbolDrawings.isNotEmpty()) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Saved Drawings (${symbolDrawings.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    TextButton(onClick = onClearAllForSymbol) {
                        Text("Clear All", color = BearishCrimson)
                    }
                }
                symbolDrawings.forEach { d ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                        shape = MaterialTheme.shapes.small,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 12.dp, vertical = 8.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(d.label, style = MaterialTheme.typography.titleSmall)
                                Text(
                                    text = buildString {
                                        append(SmartAlertEngine.formatPrice(d.startPrice))
                                        d.endPrice?.let { append(" -> ${SmartAlertEngine.formatPrice(it)}") }
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    fontFamily = JetBrainsMonoFontFamily,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            IconButton(
                                onClick = { onDeleteDrawing(d.id) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = "Delete drawing",
                                    tint = BearishCrimson
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EmergencyStopPositionsDialog(
    openPositionsCount: Int,
    onCloseAllOpenPositions: () -> Unit,
    onKeepPositionsOpen: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onKeepPositionsOpen,
        icon = {
            Icon(
                imageVector = Icons.Filled.WarningAmber,
                contentDescription = "Emergency Stop Active",
                tint = BearishCrimson
            )
        },
        title = { Text("Emergency Stop Activated") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "All automatic trading and new order submissions are now BLOCKED.",
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = "You currently have $openPositionsCount open position(s). Would you like to close all open positions now, or keep them open to manage manually?",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            Button(
                onClick = onCloseAllOpenPositions,
                colors = ButtonDefaults.buttonColors(containerColor = BearishCrimson),
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("emergency_dialog_close_all_button")
            ) {
                Text("Close All Open Trades ($openPositionsCount)", fontWeight = FontWeight.Bold)
            }
        },
        dismissButton = {
            OutlinedButton(
                onClick = onKeepPositionsOpen,
                modifier = Modifier
                    .heightIn(min = 48.dp)
                    .testTag("emergency_dialog_keep_open_button")
            ) {
                Text("Keep Open")
            }
        }
    )
}
