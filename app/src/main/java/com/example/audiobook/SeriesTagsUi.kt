package com.example.audiobook

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
fun EditSeriesAndTagsDialog(
    bookTitle: String,
    detectedSeriesHint: String,
    initialMeta: CustomBookMeta,
    existingSeriesNames: List<String>,
    existingLibraryTags: List<String>,
    onSave: (CustomBookMeta) -> Unit,
    onClearOverrides: () -> Unit,
    onRemoveFromSeries: (() -> Unit)? = null,
    onDismiss: () -> Unit
) {
    val effectiveInitialSeries = initialMeta.customSeries.ifBlank { initialMeta.aiSeries }
    val effectiveInitialOrder = initialMeta.seriesOrder ?: initialMeta.aiSeriesOrder
    var seriesText by remember(initialMeta) { mutableStateOf(effectiveInitialSeries) }
    var orderText by remember(initialMeta) { mutableStateOf(formatSeriesOrderNumber(effectiveInitialOrder)) }
    var selectedTags by remember(initialMeta) { mutableStateOf(normalizeBookTags(initialMeta.tags)) }
    var newTagInput by remember { mutableStateOf("") }
    var orderError by remember { mutableStateOf(false) }

    val allTagOptions = remember(existingLibraryTags, selectedTags) {
        normalizeBookTags(existingLibraryTags + selectedTags)
            .sortedWith { a, b -> compareNatural(a, b) }
    }

    fun addNewTagFromInput() {
        val cleaned = newTagInput.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) return
        if (selectedTags.none { it.equals(cleaned, ignoreCase = true) }) {
            selectedTags = normalizeBookTags(selectedTags + cleaned)
        }
        newTagInput = ""
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "Edit Series & Tags",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = bookTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 480.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // --- Series Name ---
                Text(
                    text = "SERIES NAME",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                OutlinedTextField(
                    value = seriesText,
                    onValueChange = { seriesText = it },
                    label = { Text("Series name (optional)") },
                    placeholder = {
                        Text(
                            if (detectedSeriesHint.isNotBlank()) "Detected: $detectedSeriesHint"
                            else "e.g. Stormlight Archive"
                        )
                    },
                    singleLine = true,
                    trailingIcon = {
                        if (seriesText.isNotEmpty()) {
                            IconButton(onClick = { seriesText = "" }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear series name")
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_series_name_input")
                )

                if (existingSeriesNames.isNotEmpty()) {
                    Text(
                        text = "Pick an existing series:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        existingSeriesNames.forEach { name ->
                            val isSelected = seriesText.trim().equals(name, ignoreCase = true)
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    seriesText = if (isSelected) "" else name
                                },
                                label = {
                                    Text(
                                        text = name,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = if (isSelected) {
                                    {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                } else null,
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.testTag("series_pick_chip_$name")
                            )
                        }
                    }
                }

                // --- Series Order ---
                OutlinedTextField(
                    value = orderText,
                    onValueChange = { raw ->
                        orderText = raw
                        orderError = raw.isNotBlank() && parseSeriesOrderInput(raw) == null
                    },
                    label = { Text("Series order (optional)") },
                    placeholder = { Text("e.g. 1, 1.5, 2") },
                    supportingText = {
                        if (orderError) {
                            Text("Enter a valid number like 1, 1.5, or 2")
                        } else {
                            Text("Supports whole numbers and novellas (1.5, 2.5)")
                        }
                    },
                    isError = orderError,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(
                        keyboardType = KeyboardType.Decimal,
                        imeAction = ImeAction.Done
                    ),
                    trailingIcon = {
                        if (orderText.isNotEmpty()) {
                            IconButton(onClick = {
                                orderText = ""
                                orderError = false
                            }) {
                                Icon(Icons.Default.Close, contentDescription = "Clear series order")
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("edit_series_order_input")
                )

                HorizontalDivider()

                // --- Custom Tags ---
                Text(
                    text = "CUSTOM TAGS",
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = newTagInput,
                        onValueChange = { newTagInput = it },
                        label = { Text("Create new tag") },
                        placeholder = { Text("Favorites, Sci-Fi, Re-read") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { addNewTagFromInput() }),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("edit_new_tag_input")
                    )
                    FilledTonalIconButton(
                        onClick = { addNewTagFromInput() },
                        enabled = newTagInput.isNotBlank(),
                        modifier = Modifier.testTag("add_new_tag_button")
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "Add tag")
                    }
                }

                if (allTagOptions.isNotEmpty()) {
                    Text(
                        text = "Tap tags to toggle:",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        allTagOptions.forEach { tag ->
                            val isSelected = selectedTags.any { it.equals(tag, ignoreCase = true) }
                            FilterChip(
                                selected = isSelected,
                                onClick = {
                                    selectedTags = if (isSelected) {
                                        selectedTags.filterNot { it.equals(tag, ignoreCase = true) }
                                    } else {
                                        normalizeBookTags(selectedTags + tag)
                                    }
                                },
                                label = {
                                    Text(
                                        text = tag,
                                        fontSize = 12.sp,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                leadingIcon = if (isSelected) {
                                    {
                                        Icon(
                                            Icons.Default.Check,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                } else {
                                    {
                                        Icon(
                                            Icons.AutoMirrored.Filled.Label,
                                            contentDescription = null,
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                },
                                shape = RoundedCornerShape(50),
                                modifier = Modifier.testTag("edit_tag_chip_$tag")
                            )
                        }
                    }
                } else {
                    Text(
                        text = "No tags yet. Type a tag above and tap + to create your first one.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                if (onRemoveFromSeries != null && (effectiveInitialSeries.isNotBlank() || detectedSeriesHint.isNotBlank())) {
                    HorizontalDivider()
                    OutlinedButton(
                        onClick = { onRemoveFromSeries() },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("remove_from_series_button")
                    ) {
                        Icon(
                            Icons.Default.Close,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Remove Book from Series")
                    }
                }

                if (!initialMeta.isEmpty() || seriesText.isNotBlank() || orderText.isNotBlank() || selectedTags.isNotEmpty()) {
                    if (onRemoveFromSeries == null) HorizontalDivider()
                    TextButton(
                        onClick = { onClearOverrides() },
                        colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                        modifier = Modifier
                            .fillMaxWidth()
                            .testTag("clear_series_tags_button")
                    ) {
                        Icon(
                            Icons.Default.DeleteSweep,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("Clear All Series & Tag Overrides")
                    }
                }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val trimmedOrder = orderText.trim()
                    val parsedOrder = if (trimmedOrder.isEmpty()) null else parseSeriesOrderInput(trimmedOrder)
                    if (trimmedOrder.isNotEmpty() && parsedOrder == null) {
                        orderError = true
                        return@Button
                    }
                    // Also include any pending tag typed into the box before tapping Save
                    val finalTags = if (newTagInput.isNotBlank()) {
                        normalizeBookTags(selectedTags + newTagInput)
                    } else {
                        normalizeBookTags(selectedTags)
                    }
                    onSave(
                        CustomBookMeta(
                            customSeries = seriesText.trim(),
                            seriesOrder = parsedOrder,
                            tags = finalTags
                        )
                    )
                },
                modifier = Modifier.testTag("save_series_tags_button")
            ) {
                Text("Save")
            }
        }
    )
}

@Composable
fun ShelfTagFilterStrip(
    availableTags: List<String>,
    selectedTag: String?,
    onSelectTag: (String?) -> Unit
) {
    if (availableTags.isEmpty()) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Label,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(15.dp)
            )
            Text(
                text = "Long-press any Audiobook or eBook to add custom tags.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        FilterChip(
            selected = selectedTag == null,
            onClick = { onSelectTag(null) },
            label = {
                Text(
                    text = "All Tagged",
                    fontSize = 12.sp,
                    fontWeight = if (selectedTag == null) FontWeight.Bold else FontWeight.Medium
                )
            },
            shape = RoundedCornerShape(50),
            modifier = Modifier.testTag("tag_filter_chip_all")
        )
        availableTags.forEach { tag ->
            val isSelected = selectedTag != null && selectedTag.equals(tag, ignoreCase = true)
            FilterChip(
                selected = isSelected,
                onClick = { onSelectTag(if (isSelected) null else tag) },
                leadingIcon = {
                    Icon(
                        imageVector = if (isSelected) Icons.Default.Check else Icons.AutoMirrored.Filled.Label,
                        contentDescription = null,
                        modifier = Modifier.size(14.dp)
                    )
                },
                label = {
                    Text(
                        text = tag,
                        fontSize = 12.sp,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                    )
                },
                shape = RoundedCornerShape(50),
                modifier = Modifier.testTag("tag_filter_chip_$tag")
            )
        }
    }
}

@Composable
fun CrossShelfSeriesBadge(
    modifier: Modifier = Modifier
) {
    Row(
        modifier = modifier
            .background(
                color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f),
                shape = RoundedCornerShape(50)
            )
            .border(
                width = 0.75.dp,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                shape = RoundedCornerShape(50)
            )
            .padding(horizontal = 6.dp, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp)
    ) {
        Icon(
            imageVector = Icons.Default.AutoStories,
            contentDescription = "Series spans Audio and eBook shelves",
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(11.dp)
        )
        Text(
            text = "Audio + eBook",
            fontSize = 9.5.sp,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            maxLines = 1
        )
    }
}

@Composable
fun BookTagPillsRow(
    tags: List<String>,
    modifier: Modifier = Modifier
) {
    if (tags.isEmpty()) return
    val visible = tags.take(2)
    val overflow = (tags.size - visible.size).coerceAtLeast(0)
    Row(
        modifier = modifier.padding(top = 3.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        visible.forEach { tag ->
            Text(
                text = tag,
                fontSize = 9.5.sp,
                fontWeight = FontWeight.Medium,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .background(
                        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.75f),
                        shape = RoundedCornerShape(6.dp)
                    )
                    .padding(horizontal = 5.dp, vertical = 1.dp)
            )
        }
        if (overflow > 0) {
            Text(
                text = "+$overflow",
                fontSize = 9.5.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.primary
            )
        }
    }
}
