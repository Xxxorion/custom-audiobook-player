package com.example.audiobook

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.AutoStories
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.MenuBook
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Launch context for the hybrid spoiler-free Recap & Glossary ModalBottomSheet.
 */
sealed class RecapSheetContext {
    data class EbookContext(
        val ebook: Ebook,
        val chapters: List<EbookChapter>,
        val currentChapterIndex: Int
    ) : RecapSheetContext()

    data class AudiobookContext(
        val book: Audiobook,
        val chapters: List<Chapter>,
        val currentTrackIndex: Int,
        val currentPositionMs: Long,
        val bookmarks: List<Bookmark>
    ) : RecapSheetContext()

    data class SeriesContext(
        val seriesKey: String,
        val seriesName: String,
        val shelfMode: String
    ) : RecapSheetContext()
}

private enum class AiRecapScope {
    THIS_BOOK,
    PREVIOUS_IN_SERIES
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RecapGlossaryBottomSheet(
    sheetContext: RecapSheetContext,
    viewModel: LibraryViewModel,
    onDismiss: () -> Unit,
    aiProvider: RecapAiProvider = GeminiRecapClient
) {
    val coroutineScope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedTab by remember { mutableIntStateOf(0) } // 0 = Characters & Places, 1 = Story Notes & Recap
    var glossarySearchQuery by remember { mutableStateOf("") }

    var glossaryEntries by remember(sheetContext) { mutableStateOf<List<GlossaryEntry>>(emptyList()) }
    var isLoadingGlossary by remember(sheetContext) { mutableStateOf(true) }

    var storyNotes by remember(sheetContext) { mutableStateOf<List<StoryNoteEntry>>(emptyList()) }
    var earlierSavedRecaps by remember(sheetContext) { mutableStateOf<List<CachedRecapEntry>>(emptyList()) }

    // Series info for spoiler-free "Previous Books in Series"
    val seriesTuple = remember(sheetContext, viewModel.books, viewModel.ebooks, viewModel.customMetaRevision) {
        when (sheetContext) {
            is RecapSheetContext.EbookContext -> {
                findEarlierBooksInSeries(
                    currentItemId = sheetContext.ebook.id,
                    currentRawSeries = "",
                    currentTitle = sheetContext.ebook.title,
                    audiobooks = viewModel.books,
                    ebooks = viewModel.ebooks,
                    customMetaMap = viewModel.customMetaMap
                )
            }
            is RecapSheetContext.AudiobookContext -> {
                findEarlierBooksInSeries(
                    currentItemId = sheetContext.book.id,
                    currentRawSeries = sheetContext.book.series,
                    currentTitle = sheetContext.book.title,
                    audiobooks = viewModel.books,
                    ebooks = viewModel.ebooks,
                    customMetaMap = viewModel.customMetaMap
                )
            }
            is RecapSheetContext.SeriesContext -> {
                val startedOrFinished = findStartedOrFinishedBooksInSeries(
                    seriesKey = sheetContext.seriesKey,
                    audiobooks = viewModel.books,
                    ebooks = viewModel.ebooks,
                    customMetaMap = viewModel.customMetaMap,
                    audioStatusOf = { viewModel.getAudiobookStatus(it) },
                    ebookStatusOf = { viewModel.getEbookStatus(it) }
                )
                sheetContext.seriesName to startedOrFinished
            }
        }
    }
    val effectiveSeriesName = seriesTuple.first
    val earlierSeriesBooks = seriesTuple.second
    val isSeriesOnlyContext = sheetContext is RecapSheetContext.SeriesContext
    val canGenerateBookRecap = !isSeriesOnlyContext
    val canGenerateSeriesRecap = effectiveSeriesName.isNotBlank() && earlierSeriesBooks.isNotEmpty()

    var selectedAiScope by remember(sheetContext, canGenerateBookRecap, canGenerateSeriesRecap) {
        mutableStateOf(
            if (canGenerateBookRecap) AiRecapScope.THIS_BOOK else AiRecapScope.PREVIOUS_IN_SERIES
        )
    }

    // Current book chapter index for cache key
    val currentBookRecapCacheKey = remember(sheetContext) {
        when (sheetContext) {
            is RecapSheetContext.EbookContext -> buildBookRecapCacheKey(
                bookId = sheetContext.ebook.id,
                chapterIndex = sheetContext.currentChapterIndex
            )
            is RecapSheetContext.AudiobookContext -> {
                val heardCount = filterAudioChaptersUpToPosition(
                    sheetContext.chapters,
                    sheetContext.currentTrackIndex,
                    sheetContext.currentPositionMs
                ).size
                val chIdx = (heardCount - 1).coerceAtLeast(sheetContext.currentTrackIndex.coerceAtLeast(0))
                buildBookRecapCacheKey(sheetContext.book.id, chIdx)
            }
            is RecapSheetContext.SeriesContext -> ""
        }
    }

    val seriesRecapCacheKey = remember(effectiveSeriesName, earlierSeriesBooks, sheetContext, viewModel.customMetaRevision) {
        if (effectiveSeriesName.isBlank() || earlierSeriesBooks.isEmpty()) {
            ""
        } else {
            val upToOrder = when (sheetContext) {
                is RecapSheetContext.EbookContext -> resolveEffectiveSeriesOrder(
                    sheetContext.ebook.id,
                    sheetContext.ebook.title,
                    viewModel.customMetaMap
                )
                is RecapSheetContext.AudiobookContext -> resolveEffectiveSeriesOrder(
                    sheetContext.book.id,
                    sheetContext.book.title,
                    viewModel.customMetaMap
                )
                is RecapSheetContext.SeriesContext -> earlierSeriesBooks.mapNotNull { it.order }.maxOrNull()
            }
            buildSeriesRecapCacheKey(effectiveSeriesName, upToOrder, earlierSeriesBooks.size)
        }
    }

    val activeCacheKey = if (selectedAiScope == AiRecapScope.THIS_BOOK && canGenerateBookRecap) {
        currentBookRecapCacheKey
    } else {
        seriesRecapCacheKey
    }
    val activeCachedRecap = viewModel.recapCache[activeCacheKey]

    var isGeneratingAiRecap by remember { mutableStateOf(false) }
    var aiErrorMessage by remember(activeCacheKey) { mutableStateOf<String?>(null) }

    val spoilerScopeSubtitle = remember(sheetContext, earlierSeriesBooks) {
        when (sheetContext) {
            is RecapSheetContext.EbookContext -> {
                val chNum = sheetContext.currentChapterIndex + 1
                "Spoiler-free through Ch. $chNum"
            }
            is RecapSheetContext.AudiobookContext -> {
                val heardChaps = filterAudioChaptersUpToPosition(
                    sheetContext.chapters,
                    sheetContext.currentTrackIndex,
                    sheetContext.currentPositionMs
                )
                if (heardChaps.isNotEmpty()) {
                    "Spoiler-free through ${heardChaps.last().title}"
                } else {
                    "Spoiler-free through ${formatTime(sheetContext.currentPositionMs)}"
                }
            }
            is RecapSheetContext.SeriesContext -> {
                if (earlierSeriesBooks.isEmpty()) {
                    "Spoiler-free • Start reading a book to build your glossary"
                } else {
                    "Spoiler-free • ${earlierSeriesBooks.size} started/finished book(s)"
                }
            }
        }
    }

    // Off-main-thread spoiler-free glossary & story notes extraction (ALWAYS works with ZERO API key)
    LaunchedEffect(sheetContext, earlierSeriesBooks, viewModel.recapCache) {
        isLoadingGlossary = true
        val extracted = withContext(Dispatchers.Default) {
            val allHighlights = loadAllEbookHighlights(viewModel.repository)
            val notesOut = mutableListOf<StoryNoteEntry>()
            val savedRecapsFromEarlier = mutableListOf<CachedRecapEntry>()

            // Helper to find latest cached recap for an earlier book
            fun findLatestCachedRecapForBook(bookId: String): CachedRecapEntry? {
                val prefix = "book:${bookId.trim()}:ch:"
                return viewModel.recapCache.values
                    .filter { it.cacheKey.startsWith(prefix) }
                    .maxByOrNull { it.updatedAtMs }
            }

            // Collect notes & saved recaps from earlier books in the series
            fun collectEarlierSeriesNotes(books: List<EarlierSeriesBookInfo>, markAsEarlier: Boolean) {
                for (prev in books) {
                    findLatestCachedRecapForBook(prev.id)?.let { cached ->
                        savedRecapsFromEarlier.add(cached)
                    }
                    if (prev.isAudio) {
                        val audioBook = viewModel.books.find { it.id == prev.id }
                        if (audioBook != null) {
                            val status = viewModel.getAudiobookStatus(audioBook)
                            val bms = viewModel.repository.loadBookBookmarks(audioBook.id)
                            val allowedBms = if (status == "FINISHED") {
                                bms
                            } else {
                                filterBookmarksUpToPosition(
                                    bookmarks = bms,
                                    currentTrackIndex = viewModel.repository.getBookTrackIndex(audioBook.id),
                                    currentPositionMs = viewModel.repository.getBookPosition(audioBook.id)
                                )
                            }
                            allowedBms.forEach { bm ->
                                notesOut.add(
                                    StoryNoteEntry(
                                        id = "prev_bm_${audioBook.id}_${bm.id}",
                                        sourceBookTitle = audioBook.title,
                                        locationLabel = bm.chapterTitle.ifBlank { formatTime(bm.positionMs) },
                                        text = bm.note.ifBlank { "Bookmark at ${formatTime(bm.positionMs)}" },
                                        isFromEarlierSeriesBook = markAsEarlier
                                    )
                                )
                            }
                        }
                    } else {
                        val eb = viewModel.ebooks.find { it.id == prev.id }
                        if (eb != null) {
                            val status = viewModel.getEbookStatus(eb)
                            val maxChap = if (status == "FINISHED") Int.MAX_VALUE else viewModel.repository.getEbookChapterIndex(eb.id)
                            val allowedHl = filterHighlightsUpToChapter(allHighlights, eb.id, maxChap)
                            allowedHl.forEach { hl ->
                                notesOut.add(
                                    StoryNoteEntry(
                                        id = "prev_hl_${hl.id}",
                                        sourceBookTitle = eb.title,
                                        locationLabel = hl.chapterTitle.ifBlank { "Ch. ${hl.chapterIndex + 1}" },
                                        text = hl.text,
                                        note = hl.note,
                                        isFromEarlierSeriesBook = markAsEarlier
                                    )
                                )
                            }
                        }
                    }
                }
            }

            val glossary: List<GlossaryEntry> = when (sheetContext) {
                is RecapSheetContext.EbookContext -> {
                    val allowedHl = filterHighlightsUpToChapter(
                        highlights = allHighlights,
                        ebookId = sheetContext.ebook.id,
                        currentChapterIndex = sheetContext.currentChapterIndex
                    )
                    allowedHl.forEach { hl ->
                        notesOut.add(
                            StoryNoteEntry(
                                id = "curr_hl_${hl.id}",
                                sourceBookTitle = sheetContext.ebook.title,
                                locationLabel = hl.chapterTitle.ifBlank { "Ch. ${hl.chapterIndex + 1}" },
                                text = hl.text,
                                note = hl.note,
                                isFromEarlierSeriesBook = false
                            )
                        )
                    }
                    collectEarlierSeriesNotes(earlierSeriesBooks, markAsEarlier = true)
                    extractOfflineGlossaryFromChapters(
                        chapters = sheetContext.chapters,
                        maxChapterIndex = sheetContext.currentChapterIndex
                    )
                }

                is RecapSheetContext.AudiobookContext -> {
                    val allowedBms = filterBookmarksUpToPosition(
                        bookmarks = sheetContext.bookmarks,
                        currentTrackIndex = sheetContext.currentTrackIndex,
                        currentPositionMs = sheetContext.currentPositionMs
                    )
                    val heardChaps = filterAudioChaptersUpToPosition(
                        chapters = sheetContext.chapters,
                        currentTrackIndex = sheetContext.currentTrackIndex,
                        currentPositionMs = sheetContext.currentPositionMs
                    )
                    allowedBms.forEach { bm ->
                        notesOut.add(
                            StoryNoteEntry(
                                id = "curr_bm_${bm.id}",
                                sourceBookTitle = sheetContext.book.title,
                                locationLabel = bm.chapterTitle.ifBlank { formatTime(bm.positionMs) },
                                text = bm.note.ifBlank { "Bookmark at ${formatTime(bm.positionMs)}" },
                                isFromEarlierSeriesBook = false
                            )
                        )
                    }
                    collectEarlierSeriesNotes(earlierSeriesBooks, markAsEarlier = true)
                    extractOfflineGlossaryFromAudioSources(
                        heardChapters = heardChaps,
                        bookmarksUpToNow = allowedBms
                    )
                }

                is RecapSheetContext.SeriesContext -> {
                    collectEarlierSeriesNotes(earlierSeriesBooks, markAsEarlier = false)
                    val perBookLists = mutableListOf<List<GlossaryEntry>>()
                    for (item in earlierSeriesBooks) {
                        if (item.isAudio) {
                            val b = viewModel.books.find { it.id == item.id } ?: continue
                            val status = viewModel.getAudiobookStatus(b)
                            val bms = viewModel.repository.loadBookBookmarks(b.id)
                            val allowedBms = if (status == "FINISHED") {
                                bms
                            } else {
                                filterBookmarksUpToPosition(
                                    bms,
                                    viewModel.repository.getBookTrackIndex(b.id),
                                    viewModel.repository.getBookPosition(b.id)
                                )
                            }
                            perBookLists.add(extractOfflineGlossaryFromAudioSources(emptyList(), allowedBms))
                        } else {
                            val eb = viewModel.ebooks.find { it.id == item.id } ?: continue
                            val status = viewModel.getEbookStatus(eb)
                            val maxChap = if (status == "FINISHED") Int.MAX_VALUE else viewModel.repository.getEbookChapterIndex(eb.id)
                            val allowedHl = filterHighlightsUpToChapter(allHighlights, eb.id, maxChap)
                            // Extract from spoiler-safe highlights/notes & cached chapters if already loaded for current ebook
                            val ebookChapters = if (eb.id == viewModel.currentEbookId && viewModel.currentEbookChapters.isNotEmpty()) {
                                viewModel.currentEbookChapters
                            } else {
                                emptyList()
                            }
                            if (ebookChapters.isNotEmpty()) {
                                perBookLists.add(extractOfflineGlossaryFromChapters(ebookChapters, maxChap))
                            } else if (allowedHl.isNotEmpty()) {
                                val syntheticChaps = allowedHl.mapIndexed { idx, hl ->
                                    EbookChapter(
                                        index = idx,
                                        title = "${eb.title} • ${hl.chapterTitle.ifBlank { "Ch. ${hl.chapterIndex + 1}" }}",
                                        bodyText = "${hl.text} ${hl.note}".trim()
                                    )
                                }
                                perBookLists.add(extractOfflineGlossaryFromChapters(syntheticChaps, syntheticChaps.lastIndex))
                            }
                        }
                    }
                    mergeGlossaryEntryLists(perBookLists)
                }
            }

            Triple(glossary, notesOut.toList(), savedRecapsFromEarlier.toList())
        }

        glossaryEntries = extracted.first
        storyNotes = extracted.second
        earlierSavedRecaps = extracted.third
        isLoadingGlossary = false
    }

    fun triggerAiRecapGeneration(scope: AiRecapScope) {
        if (isGeneratingAiRecap) return
        val apiKey = viewModel.repository.getGeminiApiKey()
        if (apiKey.isBlank()) {
            aiErrorMessage = "Add a free Gemini API key in Settings to unlock AI-written spoiler-free recaps."
            return
        }
        isGeneratingAiRecap = true
        aiErrorMessage = null

        coroutineScope.launch {
            val promptAndMeta: Pair<String, Triple<String, String, String>> = withContext(Dispatchers.Default) {
                if (scope == AiRecapScope.THIS_BOOK && canGenerateBookRecap) {
                    when (sheetContext) {
                        is RecapSheetContext.EbookContext -> {
                            val allowedChapters = filterEbookChaptersUpTo(
                                sheetContext.chapters,
                                sheetContext.currentChapterIndex
                            )
                            val currentChapTitle = allowedChapters.lastOrNull()?.title?.ifBlank {
                                "Chapter ${sheetContext.currentChapterIndex + 1}"
                            } ?: "Chapter ${sheetContext.currentChapterIndex + 1}"
                            val loc = "Chapter ${sheetContext.currentChapterIndex + 1} ($currentChapTitle)"
                            val currentBookNotes = storyNotes.filterNot { it.isFromEarlierSeriesBook }
                            val prompt = buildSpoilerFreeBookRecapPrompt(
                                bookTitle = sheetContext.ebook.title,
                                bookAuthor = sheetContext.ebook.author,
                                seriesName = effectiveSeriesName,
                                currentLocationLabel = loc,
                                readChapters = allowedChapters,
                                audioHeardChapterTitles = emptyList(),
                                storyNotesUpToNow = currentBookNotes
                            )
                            prompt to Triple(currentBookRecapCacheKey, "This Book So Far • Ch. ${sheetContext.currentChapterIndex + 1}", sheetContext.ebook.title)
                        }
                        is RecapSheetContext.AudiobookContext -> {
                            val heardChaps = filterAudioChaptersUpToPosition(
                                sheetContext.chapters,
                                sheetContext.currentTrackIndex,
                                sheetContext.currentPositionMs
                            )
                            val loc = if (heardChaps.isNotEmpty()) {
                                "${heardChaps.last().title} (${formatTime(sheetContext.currentPositionMs)})"
                            } else {
                                "Track ${sheetContext.currentTrackIndex + 1} at ${formatTime(sheetContext.currentPositionMs)}"
                            }
                            val currentBookNotes = storyNotes.filterNot { it.isFromEarlierSeriesBook }
                            val prompt = buildSpoilerFreeBookRecapPrompt(
                                bookTitle = sheetContext.book.title,
                                bookAuthor = sheetContext.book.author,
                                seriesName = effectiveSeriesName,
                                currentLocationLabel = loc,
                                readChapters = emptyList(),
                                audioHeardChapterTitles = heardChaps.map { it.title },
                                storyNotesUpToNow = currentBookNotes
                            )
                            prompt to Triple(currentBookRecapCacheKey, "This Book So Far", sheetContext.book.title)
                        }
                        is RecapSheetContext.SeriesContext -> "" to Triple("", "", "")
                    }
                } else {
                    val upcomingTitle = when (sheetContext) {
                        is RecapSheetContext.EbookContext -> sheetContext.ebook.title
                        is RecapSheetContext.AudiobookContext -> sheetContext.book.title
                        is RecapSheetContext.SeriesContext -> null
                    }
                    val earlierNotes = if (sheetContext is RecapSheetContext.SeriesContext) {
                        storyNotes
                    } else {
                        storyNotes.filter { it.isFromEarlierSeriesBook }
                    }
                    val prompt = buildSpoilerFreeSeriesRecapPrompt(
                        seriesName = effectiveSeriesName,
                        upcomingOrCurrentBookTitle = upcomingTitle,
                        earlierBooks = earlierSeriesBooks,
                        earlierCachedRecaps = earlierSavedRecaps,
                        earlierNotes = earlierNotes
                    )
                    prompt to Triple(seriesRecapCacheKey, "Previous Books in $effectiveSeriesName", effectiveSeriesName)
                }
            }

            val prompt = promptAndMeta.first
            val (cacheKey, scopeLabel, titleLabel) = promptAndMeta.second
            if (prompt.isBlank() || cacheKey.isBlank()) {
                aiErrorMessage = "Not enough reading progress yet to write a recap."
                isGeneratingAiRecap = false
                return@launch
            }

            when (val res = aiProvider.generateSpoilerFreeRecap(apiKey, prompt)) {
                is RecapGenerationResult.Success -> {
                    viewModel.saveRecapEntry(
                        CachedRecapEntry(
                            cacheKey = cacheKey,
                            scopeLabel = scopeLabel,
                            title = titleLabel,
                            recapText = res.recapText,
                            updatedAtMs = System.currentTimeMillis(),
                            modelUsed = res.modelUsed
                        )
                    )
                    aiErrorMessage = null
                }
                is RecapGenerationResult.Failure -> {
                    aiErrorMessage = res.userMessage
                }
            }
            isGeneratingAiRecap = false
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        modifier = Modifier.testTag("recap_glossary_sheet")
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.84f)
                .padding(horizontal = 20.dp)
                .padding(bottom = 20.dp)
        ) {
            // Header
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.AutoStories,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = "Recap & Glossary",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(13.dp)
                        )
                        Text(
                            text = spoilerScopeSubtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier.testTag("recap_sheet_close_button")
                ) {
                    Icon(Icons.Default.Close, contentDescription = "Close Recap & Glossary")
                }
            }

            Spacer(Modifier.height(10.dp))

            // 2-Tab Selector
            PrimaryTabRow(selectedTabIndex = selectedTab) {
                Tab(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    text = {
                        Text(
                            text = "Characters & Places",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = { Icon(Icons.Default.People, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.testTag("recap_tab_glossary")
                )
                Tab(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    text = {
                        Text(
                            text = "Story Notes & Recap",
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    icon = { Icon(Icons.Default.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp)) },
                    modifier = Modifier.testTag("recap_tab_recap")
                )
            }

            Spacer(Modifier.height(12.dp))

            if (selectedTab == 0) {
                // TAB 1: Offline Characters & Places Glossary
                if (isLoadingGlossary) {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            CircularProgressIndicator()
                            Text(
                                text = "Scanning chapters read so far...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                } else if (glossaryEntries.isEmpty()) {
                    Box(
                        modifier = Modifier.weight(1f).fillMaxWidth().padding(24.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = when (sheetContext) {
                                is RecapSheetContext.EbookContext ->
                                    "No recurring characters or places detected yet. Keep reading to build your offline glossary."
                                is RecapSheetContext.AudiobookContext ->
                                    "No character names or notes detected yet. Add bookmarks with notes or listen further through chapters to populate your offline glossary."
                                is RecapSheetContext.SeriesContext ->
                                    "Start reading or add notes/bookmarks in earlier books of this series to build a spoiler-free glossary."
                            },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    val filteredGlossary = remember(glossaryEntries, glossarySearchQuery) {
                        val q = glossarySearchQuery.trim()
                        if (q.isEmpty()) glossaryEntries
                        else glossaryEntries.filter {
                            it.term.contains(q, ignoreCase = true) ||
                                it.contextLines.any { line -> line.contains(q, ignoreCase = true) }
                        }
                    }

                    if (glossaryEntries.size > 6) {
                        OutlinedTextField(
                            value = glossarySearchQuery,
                            onValueChange = { glossarySearchQuery = it },
                            placeholder = { Text("Filter characters or places...") },
                            leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                            trailingIcon = {
                                if (glossarySearchQuery.isNotEmpty()) {
                                    IconButton(onClick = { glossarySearchQuery = "" }) {
                                        Icon(Icons.Default.Close, contentDescription = "Clear filter")
                                    }
                                }
                            },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(bottom = 10.dp)
                        )
                    }

                    LazyColumn(
                        modifier = Modifier.weight(1f).fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        contentPadding = PaddingValues(bottom = 16.dp)
                    ) {
                        items(items = filteredGlossary, key = { it.term.lowercase() }) { entry ->
                            GlossaryEntryCard(entry = entry)
                        }
                    }
                }
            } else {
                // TAB 2: Story Notes & Spoiler-Free Recap
                val hasGeminiKey = viewModel.geminiApiKey.isNotBlank()

                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    contentPadding = PaddingValues(bottom = 20.dp)
                ) {
                    // AI Recap Card
                    item(key = "ai_recap_section") {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.45f),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.AutoAwesome,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        text = "Spoiler-Free AI Recap",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                }

                                if (!hasGeminiKey) {
                                    Text(
                                        text = "Add a free Gemini API key in Settings to unlock AI-written spoiler-free recaps.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.testTag("recap_no_api_key_note")
                                    )
                                } else {
                                    // Scope selector chips when both options apply
                                    if (canGenerateBookRecap && canGenerateSeriesRecap) {
                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                                        ) {
                                            FilterChip(
                                                selected = selectedAiScope == AiRecapScope.THIS_BOOK,
                                                onClick = { selectedAiScope = AiRecapScope.THIS_BOOK },
                                                label = { Text("This Book So Far", fontSize = 12.sp) },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("recap_scope_this_book")
                                            )
                                            FilterChip(
                                                selected = selectedAiScope == AiRecapScope.PREVIOUS_IN_SERIES,
                                                onClick = { selectedAiScope = AiRecapScope.PREVIOUS_IN_SERIES },
                                                label = { Text("Previous Books in Series", fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                                                modifier = Modifier
                                                    .weight(1f)
                                                    .testTag("recap_scope_prev_series")
                                            )
                                        }
                                    } else if (isSeriesOnlyContext && !canGenerateSeriesRecap) {
                                        Text(
                                            text = "Finish or start an earlier book in this series before generating a spoiler-free series recap.",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }

                                    if (canGenerateBookRecap || canGenerateSeriesRecap) {
                                        if (activeCachedRecap != null) {
                                            Surface(
                                                shape = RoundedCornerShape(14.dp),
                                                color = MaterialTheme.colorScheme.surface,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Column(
                                                    modifier = Modifier.padding(12.dp),
                                                    verticalArrangement = Arrangement.spacedBy(8.dp)
                                                ) {
                                                    Row(
                                                        modifier = Modifier.fillMaxWidth(),
                                                        horizontalArrangement = Arrangement.SpaceBetween,
                                                        verticalAlignment = Alignment.CenterVertically
                                                    ) {
                                                        Text(
                                                            text = activeCachedRecap.scopeLabel.ifBlank { "Saved Recap" },
                                                            style = MaterialTheme.typography.labelSmall,
                                                            fontWeight = FontWeight.Bold,
                                                            color = MaterialTheme.colorScheme.primary
                                                        )
                                                        TextButton(
                                                            onClick = { triggerAiRecapGeneration(selectedAiScope) },
                                                            enabled = !isGeneratingAiRecap,
                                                            modifier = Modifier.testTag("recap_refresh_button")
                                                        ) {
                                                            Icon(
                                                                imageVector = Icons.Default.Refresh,
                                                                contentDescription = null,
                                                                modifier = Modifier.size(16.dp)
                                                            )
                                                            Spacer(Modifier.width(4.dp))
                                                            Text("Refresh")
                                                        }
                                                    }
                                                    Text(
                                                        text = activeCachedRecap.recapText,
                                                        style = MaterialTheme.typography.bodyMedium,
                                                        lineHeight = 21.sp
                                                    )
                                                }
                                            }
                                        }

                                        if (isGeneratingAiRecap) {
                                            Row(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(vertical = 6.dp),
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                                            ) {
                                                CircularProgressIndicator(
                                                    modifier = Modifier.size(20.dp),
                                                    strokeWidth = 2.dp
                                                )
                                                Text(
                                                    text = "Writing spoiler-free recap...",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                            }
                                        } else if (activeCachedRecap == null) {
                                            Button(
                                                onClick = { triggerAiRecapGeneration(selectedAiScope) },
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .defaultMinSize(minHeight = 48.dp)
                                                    .testTag("recap_generate_ai_button")
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.AutoAwesome,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(18.dp)
                                                )
                                                Spacer(Modifier.width(8.dp))
                                                Text(
                                                    text = if (selectedAiScope == AiRecapScope.THIS_BOOK && canGenerateBookRecap) {
                                                        "Generate AI Recap (This Book So Far)"
                                                    } else {
                                                        "Generate AI Recap (Previous Books in Series)"
                                                    },
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }

                                        if (aiErrorMessage != null) {
                                            Surface(
                                                shape = RoundedCornerShape(10.dp),
                                                color = MaterialTheme.colorScheme.errorContainer,
                                                modifier = Modifier.fillMaxWidth()
                                            ) {
                                                Text(
                                                    text = aiErrorMessage!!,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onErrorContainer,
                                                    modifier = Modifier.padding(10.dp)
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    // Previously Saved Recaps from Earlier Books in Same Series
                    if (earlierSavedRecaps.isNotEmpty()) {
                        item(key = "earlier_recaps_header") {
                            Text(
                                text = "SAVED RECAPS FROM EARLIER BOOKS IN SERIES",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        items(items = earlierSavedRecaps, key = { "saved_recap_${it.cacheKey}" }) { saved ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Text(
                                        text = saved.title.ifBlank { saved.scopeLabel },
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = saved.recapText,
                                        style = MaterialTheme.typography.bodySmall,
                                        lineHeight = 19.sp
                                    )
                                }
                            }
                        }
                    }

                    // User's Highlights, Notes & Bookmarks (Spoiler-Free)
                    item(key = "story_notes_header") {
                        Text(
                            text = "YOUR HIGHLIGHTS, NOTES & BOOKMARKS SO FAR",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }

                    if (storyNotes.isEmpty()) {
                        item(key = "story_notes_empty") {
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "No highlights, notes, or bookmarks recorded up to this point yet. Any passages you highlight or bookmark will appear here without spoilers.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.padding(14.dp)
                                )
                            }
                        }
                    } else {
                        items(items = storyNotes, key = { it.id }) { item ->
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Text(
                                            text = "${item.sourceBookTitle} • ${item.locationLabel}",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.primary,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            modifier = Modifier.weight(1f)
                                        )
                                        if (item.isFromEarlierSeriesBook) {
                                            Text(
                                                text = "Earlier book",
                                                fontSize = 10.sp,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                                                modifier = Modifier
                                                    .background(
                                                        MaterialTheme.colorScheme.secondaryContainer,
                                                        RoundedCornerShape(50)
                                                    )
                                                    .padding(horizontal = 7.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Text(
                                        text = item.text,
                                        style = MaterialTheme.typography.bodySmall,
                                        fontStyle = FontStyle.Italic,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (item.note.isNotBlank()) {
                                        Text(
                                            text = "Note: ${item.note}",
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GlossaryEntryCard(entry: GlossaryEntry) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = entry.term,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primaryContainer
                ) {
                    Text(
                        text = "${entry.mentionCount}×",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            Text(
                text = "First seen: ${entry.firstSeenLabel}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.primary
            )
            entry.contextLines.forEach { snippet ->
                Text(
                    text = "“$snippet”",
                    style = MaterialTheme.typography.bodySmall,
                    fontStyle = FontStyle.Italic,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}
