package com.example.audiobook

import android.graphics.Bitmap
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Book
import androidx.compose.material.icons.filled.Headphones
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.activity.compose.BackHandler

/**
 * Prominent pill/banner button to trigger Gemini AI series organization from the Series shelf.
 */
@Composable
fun OrganizeSeriesAiBanner(
    isOrganizing: Boolean,
    hasApiKey: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        onClick = onClick,
        enabled = !isOrganizing,
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.72f),
        border = androidx.compose.foundation.BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.primary.copy(alpha = 0.25f)
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("shelf_organize_series_ai_button")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(36.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center
            ) {
                if (isOrganizing) {
                    CircularProgressIndicator(
                        modifier = Modifier.size(18.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.primary
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.AutoAwesome,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = if (isOrganizing) "Organizing Series with AI..." else "Organize Series with AI",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSecondaryContainer
                )
                Text(
                    text = if (hasApiKey) {
                        "Auto-group real book series & detect missing titles"
                    } else {
                        "Add a free Gemini API key in Settings to auto-group series"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.8f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

/**
 * Audible-style stacked cover silhouette showing subtle layered cards behind the main book cover.
 */
@Composable
private fun StackedSeriesCoverArt(
    bitmap: Bitmap?,
    isAudio: Boolean,
    width: Dp,
    height: Dp,
    modifier: Modifier = Modifier
) {
    val stackGap = 7.dp
    Box(
        modifier = modifier.size(width = width + stackGap * 2, height = height + 6.dp),
        contentAlignment = Alignment.BottomStart
    ) {
        // Back-most stacked book card
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 0.dp, end = 0.dp)
                .size(width = width - 4.dp, height = height - 4.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                .border(
                    width = 0.8.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                    shape = RoundedCornerShape(10.dp)
                )
        )
        // Middle stacked book card
        Box(
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(top = 3.dp, end = stackGap)
                .size(width = width - 2.dp, height = height - 2.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.82f))
                .border(
                    width = 0.9.dp,
                    color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(10.dp)
                )
        )
        // Front primary cover
        Surface(
            shape = RoundedCornerShape(10.dp),
            tonalElevation = 4.dp,
            shadowElevation = 4.dp,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .size(width = width, height = height)
        ) {
            if (bitmap != null) {
                Image(
                    bitmap = bitmap.asImageBitmap(),
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize()
                )
            } else {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (isAudio) Icons.Default.Headphones else Icons.Default.MenuBook,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(34.dp)
                    )
                }
            }
        }
    }
}

/**
 * Audible-style collapsed Series card for GRID or LIST shelf modes.
 */
@Composable
fun <T> CollapsedSeriesCard(
    group: CollapsedSeriesGroup<T>,
    isAudio: Boolean,
    viewMode: String,
    coverRevision: Int,
    loadCover: suspend (T) -> Bitmap?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var coverBitmap by remember(group.seriesKey, group.featuredItem, coverRevision) {
        mutableStateOf<Bitmap?>(null)
    }
    LaunchedEffect(group.seriesKey, group.featuredItem, coverRevision) {
        coverBitmap = loadCover(group.featuredItem)
    }

    val bookNumLabel = formatBookNumberLabel(group.featuredBookNumber)
    val subtitleLine = if (bookNumLabel.isNotEmpty()) {
        "$bookNumLabel: ${group.featuredItemTitle}"
    } else {
        group.featuredItemTitle
    }
    val countLabel = formatSeriesCountLabel(group.ownedCount, group.totalKnownCount)
    val authorAndCount = if (group.author.isNotBlank() && !group.author.equals("Unknown Author", ignoreCase = true)) {
        "${group.author} • $countLabel"
    } else {
        countLabel
    }

    if (viewMode == "GRID") {
        Card(
            onClick = onClick,
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
            ),
            modifier = modifier
                .fillMaxWidth()
                .testTag("collapsed_series_card_${group.seriesKey}")
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    val coverW = if (isAudio) 118.dp else 98.dp
                    val coverH = if (isAudio) 118.dp else 142.dp
                    StackedSeriesCoverArt(
                        bitmap = coverBitmap,
                        isAudio = isAudio,
                        width = coverW,
                        height = coverH
                    )
                    // Compact title count pill overlaid top-right
                    Surface(
                        color = MaterialTheme.colorScheme.primary,
                        shape = RoundedCornerShape(50),
                        modifier = Modifier.align(Alignment.TopEnd)
                    ) {
                        Text(
                            text = if (group.totalKnownCount > group.ownedCount) {
                                "${group.ownedCount}/${group.totalKnownCount}"
                            } else {
                                "${group.ownedCount}"
                            },
                            fontSize = 10.sp,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.padding(horizontal = 7.dp, vertical = 2.dp)
                        )
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = group.seriesName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitleLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = authorAndCount,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (group.isCrossShelf) {
                        Spacer(Modifier.height(2.dp))
                        CrossShelfSeriesBadge()
                    }
                }
            }
        }
    } else {
        Card(
            onClick = onClick,
            shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
            ),
            modifier = modifier
                .fillMaxWidth()
                .testTag("collapsed_series_card_${group.seriesKey}")
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)
            ) {
                StackedSeriesCoverArt(
                    bitmap = coverBitmap,
                    isAudio = isAudio,
                    width = if (isAudio) 70.dp else 58.dp,
                    height = if (isAudio) 70.dp else 84.dp
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(3.dp)
                ) {
                    Text(
                        text = group.seriesName,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = subtitleLine,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = authorAndCount,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (group.isCrossShelf) {
                        Spacer(Modifier.height(2.dp))
                        CrossShelfSeriesBadge()
                    }
                }
            }
        }
    }
}

/**
 * Dedicated Series Detail Screen showing owned books (sorted Book 1 upward) merged with
 * unowned books from the cached seriesCatalog with a prominent "Get" pill button.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalFoundationApi::class)
@Composable
fun SeriesDetailScreen(
    seriesKey: String,
    seriesName: String,
    shelfMode: String,
    viewModel: LibraryViewModel,
    onBack: () -> Unit,
    onOpenAudiobook: (Audiobook) -> Unit,
    onOpenEbook: (Ebook) -> Unit,
    onLongPressOwnedBook: (itemId: String, title: String, author: String, detectedSeries: String) -> Unit,
    onOpenRecapGlossary: () -> Unit = {}
) {
    BackHandler { onBack() }

    val customMetaMap = viewModel.customMetaMap
    val seriesCatalog = viewModel.seriesCatalog

    val rows = remember(
        seriesKey,
        shelfMode,
        viewModel.books,
        viewModel.ebooks,
        viewModel.customMetaRevision,
        seriesCatalog
    ) {
        val normKey = normalizeSeriesKey(seriesKey)
        val ownedRows: List<SeriesDetailRow> = if (shelfMode == "AUDIO") {
            viewModel.books.filter { b ->
                normalizeSeriesKey(resolveEffectiveSeriesName(b.id, b.series, b.title, customMetaMap)) == normKey
            }.map { b ->
                SeriesDetailRow.OwnedAudio(
                    book = b,
                    bookNumber = resolveEffectiveSeriesOrder(b.id, b.title, customMetaMap)
                )
            }
        } else {
            viewModel.ebooks.filter { eb ->
                normalizeSeriesKey(resolveEffectiveSeriesName(eb.id, "", eb.title, customMetaMap)) == normKey
            }.map { eb ->
                SeriesDetailRow.OwnedEbook(
                    ebook = eb,
                    bookNumber = resolveEffectiveSeriesOrder(eb.id, eb.title, customMetaMap)
                )
            }
        }
        val catalogEntries = seriesCatalog[normKey].orEmpty()
        mergeSeriesRowsWithCatalog(ownedRows, catalogEntries)
    }

    val ownedCount = rows.count { it !is SeriesDetailRow.Missing }
    val totalCount = rows.size
    val subtitleCount = formatSeriesCountLabel(ownedCount, totalCount)
    val isCrossShelf = remember(viewModel.books, viewModel.ebooks, viewModel.customMetaRevision, seriesKey) {
        viewModel.crossShelfSeriesKeys().contains(normalizeSeriesKey(seriesKey))
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    IconButton(
                        onClick = onBack,
                        modifier = Modifier.testTag("series_detail_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back to shelf"
                        )
                    }
                },
                title = {
                    Column {
                        Text(
                            text = seriesName.ifBlank { "Series" },
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Text(
                                text = subtitleCount,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (isCrossShelf) {
                                CrossShelfSeriesBadge()
                            }
                        }
                    }
                },
                actions = {
                    TextButton(
                        onClick = onOpenRecapGlossary,
                        modifier = Modifier
                            .defaultMinSize(minHeight = 48.dp)
                            .testTag("series_recap_glossary_button")
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoStories,
                            contentDescription = "Recap & Glossary",
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "Recap",
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            )
        }
    ) { innerPadding ->
        if (rows.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(
                        imageVector = Icons.Default.AutoStories,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = "No books remain in this series.",
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = onBack) {
                        Text("Back to Shelf")
                    }
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "series_hint_bar") {
                    Text(
                        text = "Long-press any owned book to edit its series name, order, or remove it from this series.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                    )
                }

                items(
                    items = rows,
                    key = { row ->
                        when (row) {
                            is SeriesDetailRow.OwnedAudio -> "owned_audio_${row.book.id}"
                            is SeriesDetailRow.OwnedEbook -> "owned_ebook_${row.ebook.id}"
                            is SeriesDetailRow.Missing -> "missing_${row.entry.bookNumber}_${row.entry.title}"
                        }
                    }
                ) { row ->
                    when (row) {
                        is SeriesDetailRow.OwnedAudio -> {
                            OwnedAudioSeriesRow(
                                book = row.book,
                                bookNumber = row.bookNumber,
                                viewModel = viewModel,
                                onPlay = { onOpenAudiobook(row.book) },
                                onLongPress = {
                                    onLongPressOwnedBook(
                                        row.book.id,
                                        row.book.title,
                                        row.book.author,
                                        seriesName
                                    )
                                }
                            )
                        }
                        is SeriesDetailRow.OwnedEbook -> {
                            OwnedEbookSeriesRow(
                                ebook = row.ebook,
                                bookNumber = row.bookNumber,
                                viewModel = viewModel,
                                onRead = { onOpenEbook(row.ebook) },
                                onLongPress = {
                                    onLongPressOwnedBook(
                                        row.ebook.id,
                                        row.ebook.title,
                                        row.ebook.author,
                                        seriesName
                                    )
                                }
                            )
                        }
                        is SeriesDetailRow.Missing -> {
                            MissingSeriesBookRow(entry = row.entry)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OwnedAudioSeriesRow(
    book: Audiobook,
    bookNumber: Double?,
    viewModel: LibraryViewModel,
    onPlay: () -> Unit,
    onLongPress: () -> Unit
) {
    var coverBitmap by remember(book.id, viewModel.coverRevision) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(book.id, viewModel.coverRevision) {
        coverBitmap = viewModel.repository.getOrFetchCoverArt(book)
    }

    val status = remember(book.id, viewModel.progressRevision, viewModel.completedBooksCount) {
        viewModel.getAudiobookStatus(book)
    }
    val progressFraction = remember(book.id, viewModel.progressRevision, viewModel.completedBooksCount) {
        if (status == "FINISHED") {
            1f
        } else {
            val savedDur = viewModel.repository.getCachedBookDuration(book.id)
            val savedPos = viewModel.repository.getBookPosition(book.id)
            val savedTrack = viewModel.repository.getBookTrackIndex(book.id)
            val trackDurs = viewModel.repository.getCachedTrackDurations(book.id)
            val totalOffset = bookOffsetMs(trackDurs, savedTrack, savedPos)
            if (savedDur > 0L) (totalOffset.toFloat() / savedDur).coerceIn(0f, 1f) else 0f
        }
    }
    val statusText = when {
        status == "FINISHED" -> "Finished"
        progressFraction > 0.01f -> "${(progressFraction * 100).toInt()}% listened"
        status == "READING" -> "In progress"
        else -> "Not started"
    }
    val bookLabel = formatBookNumberLabel(bookNumber)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = onPlay,
                onLongClick = onLongPress
            )
            .testTag("series_owned_audio_${book.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                tonalElevation = 2.dp,
                modifier = Modifier.size(68.dp)
            ) {
                if (coverBitmap != null) {
                    Image(
                        bitmap = coverBitmap!!.asImageBitmap(),
                        contentDescription = book.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.Headphones,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (bookLabel.isNotEmpty()) {
                    Text(
                        text = bookLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = book.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = book.author,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (progressFraction > 0f) {
                    LinearProgressIndicator(
                        progress = { progressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                    )
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            FilledTonalButton(
                onClick = onPlay,
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(4.dp))
                Text("Play", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun OwnedEbookSeriesRow(
    ebook: Ebook,
    bookNumber: Double?,
    viewModel: LibraryViewModel,
    onRead: () -> Unit,
    onLongPress: () -> Unit
) {
    var coverBitmap by remember(ebook.id, viewModel.coverRevision) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(ebook.id, viewModel.coverRevision) {
        coverBitmap = viewModel.repository.getOrFetchEbookCoverArt(ebook)
    }

    val totalChaps = remember(ebook.id, viewModel.progressRevision) {
        viewModel.repository.getEbookTotalChapters(ebook.id)
    }
    val currChap = remember(ebook.id, viewModel.progressRevision) {
        viewModel.repository.getEbookChapterIndex(ebook.id)
    }
    val status = remember(ebook.id, viewModel.progressRevision) {
        viewModel.getEbookStatus(ebook)
    }
    val progressFraction = when {
        status == "FINISHED" -> 1f
        totalChaps > 0 && status == "READING" -> ((currChap + 1).toFloat() / totalChaps).coerceIn(0.03f, 1f)
        else -> 0f
    }
    val statusText = when {
        status == "FINISHED" -> "Finished"
        totalChaps > 0 && status == "READING" -> "Ch. ${currChap + 1} of $totalChaps"
        status == "READING" -> "Reading"
        else -> "Unread"
    }
    val bookLabel = formatBookNumberLabel(bookNumber)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = onRead,
                onLongClick = onLongPress
            )
            .testTag("series_owned_ebook_${ebook.id}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                tonalElevation = 2.dp,
                modifier = Modifier.size(width = 56.dp, height = 80.dp)
            ) {
                if (coverBitmap != null) {
                    Image(
                        bitmap = coverBitmap!!.asImageBitmap(),
                        contentDescription = ebook.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize()
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.6f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Default.MenuBook,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer
                        )
                    }
                }
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (bookLabel.isNotEmpty()) {
                    Text(
                        text = bookLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
                Text(
                    text = ebook.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = ebook.author,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (progressFraction > 0f) {
                    LinearProgressIndicator(
                        progress = { progressFraction },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(4.dp)
                            .clip(RoundedCornerShape(50))
                    )
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            FilledTonalButton(
                onClick = onRead,
                shape = RoundedCornerShape(50),
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                modifier = Modifier.defaultMinSize(minHeight = 48.dp)
            ) {
                Icon(
                    imageVector = Icons.Default.MenuBook,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(Modifier.width(5.dp))
                Text("Read", fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/**
 * Unowned book in a series from seriesCatalog, shown with a muted placeholder cover
 * and a prominent yellow/amber pill button labeled "Get".
 */
@Composable
private fun MissingSeriesBookRow(
    entry: SeriesCatalogEntry
) {
    val bookLabel = formatBookNumberLabel(entry.bookNumber)
    val getButtonContainer = Color(0xFFF5B800)
    val getButtonContent = Color(0xFF1A1400)

    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.22f),
        border = androidx.compose.foundation.BorderStroke(
            width = 1.dp,
            color = MaterialTheme.colorScheme.outline.copy(alpha = 0.28f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("series_missing_row_${entry.title}")
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(width = 58.dp, height = 74.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f))
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                        shape = RoundedCornerShape(10.dp)
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.Book,
                    contentDescription = "Not in library",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f),
                    modifier = Modifier.size(28.dp)
                )
            }

            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(3.dp)
            ) {
                if (bookLabel.isNotEmpty()) {
                    Text(
                        text = bookLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = entry.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.86f),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                if (entry.author.isNotBlank()) {
                    Text(
                        text = entry.author,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Text(
                    text = "Not in library",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.8f)
                )
            }

            Button(
                onClick = {
                    // TODO: Wire affiliate store link later
                },
                shape = RoundedCornerShape(50),
                colors = ButtonDefaults.buttonColors(
                    containerColor = getButtonContainer,
                    contentColor = getButtonContent
                ),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 10.dp),
                modifier = Modifier
                    .defaultMinSize(minHeight = 48.dp)
                    .testTag("series_missing_get_button")
            ) {
                Text(
                    text = "Get",
                    fontWeight = FontWeight.ExtraBold,
                    fontSize = 14.sp
                )
            }
        }
    }
}
