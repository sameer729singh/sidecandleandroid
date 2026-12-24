package com.sidecandle.app.ui.history

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.ui.theme.BearishCrimson
import com.example.ui.theme.BullishEmerald
import com.example.ui.theme.BullishEmeraldContainer
import com.example.ui.theme.GoldAmber
import com.example.ui.theme.OnBullishEmerald
import com.sidecandle.app.cloud.JournalTagCatalog
import com.sidecandle.app.cloud.TradeJournalEntry
import com.sidecandle.app.db.TradeSnapshotEntity

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun TradeJournalEditorDialog(
    tradeKey: String,
    symbol: String,
    direction: String,
    pnlSummary: String?,
    existingEntry: TradeJournalEntry?,
    snapshot: TradeSnapshotEntity? = null,
    onSave: (setupTags: List<String>, disciplineTags: List<String>, rating: Int, notes: String) -> Unit,
    onDelete: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    var selectedSetupTags by remember(tradeKey, existingEntry) {
        mutableStateOf(existingEntry?.setupTags?.toSet() ?: emptySet())
    }
    var selectedDisciplineTags by remember(tradeKey, existingEntry) {
        mutableStateOf(existingEntry?.disciplineTags?.toSet() ?: emptySet())
    }
    var rating by remember(tradeKey, existingEntry) {
        mutableIntStateOf(existingEntry?.ratingInt ?: 0)
    }
    var notes by remember(tradeKey, existingEntry) {
        mutableStateOf(existingEntry?.notes ?: "")
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = com.example.ui.theme.SideCandleTheme.palette.cardSurface,
        scrimColor = Color.Black.copy(alpha = 0.45f),
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 18.dp)
                .padding(bottom = 18.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            // Sheet Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Trade Journal — $symbol",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = buildString {
                            append(direction.uppercase())
                            if (!pnlSummary.isNullOrBlank()) {
                                append(" • ")
                                append(pnlSummary)
                            }
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(Icons.Filled.Close, contentDescription = "Close journal")
                }
            }

            // Auto-Captured Entry / Exit Chart Snapshot Preview
            TradeSnapshotPreviewSection(snapshot = snapshot)

            // Execution Rating (1..5 stars)
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "Execution Rating",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = com.example.ui.theme.SideCandleTheme.palette.inputSurface,
                    border = BorderStroke(1.dp, com.example.ui.theme.SideCandleTheme.palette.hairline),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                        horizontalArrangement = Arrangement.SpaceEvenly,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        (1..5).forEach { star ->
                            IconButton(
                                onClick = { rating = if (rating == star) 0 else star },
                                modifier = Modifier
                                    .size(48.dp)
                                    .testTag("journal_rating_star_$star")
                            ) {
                                Icon(
                                    imageVector = if (star <= rating) Icons.Filled.Star else Icons.Outlined.StarOutline,
                                    contentDescription = "Rate $star stars",
                                    tint = if (star <= rating) GoldAmber else MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(25.dp)
                                )
                            }
                        }
                    }
                }
            }

            // Quick Emotion & Mistake Tags
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Emotion & Mistake Tags",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    JournalTagCatalog.EMOTION_MISTAKE_TAGS.forEach { tag ->
                        val selected = tag in selectedDisciplineTags
                        val isPositive = tag == "Good Setup" || tag == "Followed Plan"
                        FilterChip(
                            selected = selected,
                            onClick = {
                                selectedDisciplineTags = if (selected) {
                                    selectedDisciplineTags - tag
                                } else if (selectedDisciplineTags.size < 10) {
                                    selectedDisciplineTags + tag
                                } else {
                                    selectedDisciplineTags
                                }
                            },
                            label = { Text(tag) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = if (isPositive) BullishEmeraldContainer else BearishCrimson.copy(alpha = 0.22f),
                                selectedLabelColor = if (isPositive) BullishEmerald else BearishCrimson
                            ),
                            modifier = Modifier.testTag("journal_discipline_tag_$tag")
                        )
                    }
                }
            }

            // Setup Tags
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(
                    text = "Setup Tags",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    JournalTagCatalog.SETUP_TAGS.forEach { tag ->
                        val selected = tag in selectedSetupTags
                        FilterChip(
                            selected = selected,
                            onClick = {
                                selectedSetupTags = if (selected) {
                                    selectedSetupTags - tag
                                } else if (selectedSetupTags.size < 10) {
                                    selectedSetupTags + tag
                                } else {
                                    selectedSetupTags
                                }
                            },
                            label = { Text(tag) },
                            modifier = Modifier.testTag("journal_setup_tag_$tag")
                        )
                    }
                }
            }

            // Notes Field (auto-synced to cloud)
            OutlinedTextField(
                value = notes,
                onValueChange = { if (it.length <= 1000) notes = it },
                label = { Text("Trade Notes & Lessons") },
                placeholder = { Text("What went well? What would you improve next time?") },
                supportingText = { Text("${notes.length}/1000 • Auto-synced to cloud") },
                minLines = 3,
                maxLines = 5,
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("journal_notes_input")
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (existingEntry != null && onDelete != null) {
                    TextButton(
                        onClick = onDelete,
                        modifier = Modifier.testTag("journal_delete_button")
                    ) {
                        Icon(
                            imageVector = Icons.Filled.DeleteOutline,
                            contentDescription = null,
                            tint = BearishCrimson,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Remove", color = BearishCrimson)
                    }
                } else {
                    Spacer(modifier = Modifier.width(1.dp))
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(onClick = onDismiss) {
                        Text("Cancel")
                    }
                    Button(
                        onClick = {
                            onSave(
                                selectedSetupTags.toList(),
                                selectedDisciplineTags.toList(),
                                rating,
                                notes.trim()
                            )
                        },
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = com.example.ui.theme.SideCandleTheme.palette.heroNavyStart,
                            contentColor = Color.White
                        ),
                        modifier = Modifier
                            .heightIn(min = 48.dp)
                            .testTag("journal_save_button")
                    ) {
                        Text("Save Note", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    }
}
