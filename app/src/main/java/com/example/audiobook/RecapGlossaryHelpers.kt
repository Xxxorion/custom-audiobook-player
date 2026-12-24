package com.example.audiobook

import org.json.JSONObject
import java.util.Locale

const val MAX_RECAP_PROMPT_CHARS = 24_000

/**
 * Offline extracted recurring character, place, or notable term found ONLY within
 * content the user has already read/heard (strictly spoiler-free).
 */
data class GlossaryEntry(
    val term: String,
    val mentionCount: Int,
    val firstSeenChapterIndex: Int,
    val firstSeenLabel: String,
    val contextLines: List<String>
)

/**
 * Unified story note / highlight / bookmark item for Tab 2 ("Story Notes & Recap").
 */
data class StoryNoteEntry(
    val id: String,
    val sourceBookTitle: String,
    val locationLabel: String,
    val text: String,
    val note: String = "",
    val isFromEarlierSeriesBook: Boolean = false
)

/**
 * Cached AI-generated spoiler-free recap persisted inside library.json under "recapCache".
 */
data class CachedRecapEntry(
    val cacheKey: String,
    val scopeLabel: String,
    val title: String,
    val recapText: String,
    val updatedAtMs: Long,
    val modelUsed: String = ""
)

/**
 * Represents an earlier book in the same unified series (Audiobook or eBook).
 */
data class EarlierSeriesBookInfo(
    val id: String,
    val title: String,
    val author: String,
    val isAudio: Boolean,
    val order: Double?
)

/**
 * Deterministic cache key for a single book's spoiler-free recap up to [chapterIndex].
 */
fun buildBookRecapCacheKey(bookId: String, chapterIndex: Int): String {
    return "book:${bookId.trim()}:ch:${chapterIndex.coerceAtLeast(0)}"
}

/**
 * Deterministic cache key for a series catch-up recap covering earlier books up to [upToOrder].
 */
fun buildSeriesRecapCacheKey(seriesName: String, upToOrder: Double?, earlierCount: Int): String {
    val normSeries = normalizeSeriesKey(seriesName)
    val orderPart = if (upToOrder != null && !upToOrder.isNaN() && !upToOrder.isInfinite()) {
        formatSeriesOrderNumber(upToOrder)
    } else {
        "count_${earlierCount.coerceAtLeast(0)}"
    }
    return "series:$normSeries:upto:$orderPart"
}

fun recapCacheToJson(cache: Map<String, CachedRecapEntry>): JSONObject {
    val root = JSONObject()
    for ((key, entry) in cache) {
        val cleanKey = key.trim()
        if (cleanKey.isEmpty() || entry.recapText.isBlank()) continue
        root.put(
            cleanKey,
            JSONObject().apply {
                put("cacheKey", cleanKey)
                put("scopeLabel", entry.scopeLabel)
                put("title", entry.title)
                put("recapText", entry.recapText)
                put("updatedAtMs", entry.updatedAtMs)
                if (entry.modelUsed.isNotBlank()) put("modelUsed", entry.modelUsed)
            }
        )
    }
    return root
}

fun recapCacheFromJson(root: JSONObject?): Map<String, CachedRecapEntry> {
    if (root == null) return emptyMap()
    val result = LinkedHashMap<String, CachedRecapEntry>()
    val keys = root.keys()
    while (keys.hasNext()) {
        val key = keys.next()
        val obj = root.optJSONObject(key) ?: continue
        val text = obj.optString("recapText", "").trim()
        if (text.isEmpty()) continue
        result[key] = CachedRecapEntry(
            cacheKey = obj.optString("cacheKey", key).ifBlank { key },
            scopeLabel = obj.optString("scopeLabel", ""),
            title = obj.optString("title", ""),
            recapText = text,
            updatedAtMs = obj.optLong("updatedAtMs", 0L),
            modelUsed = obj.optString("modelUsed", "")
        )
    }
    return result
}

// =========================================================================
// STRICT SPOILER-PROTECTION FILTERS
// =========================================================================

/**
 * Returns ONLY eBook chapters from index 0 through [currentChapterIndex] inclusive.
 * Never includes any chapter past the user's current reading chapter.
 */
fun filterEbookChaptersUpTo(
    chapters: List<EbookChapter>,
    currentChapterIndex: Int
): List<EbookChapter> {
    if (chapters.isEmpty() || currentChapterIndex < 0) return emptyList()
    val limit = currentChapterIndex.coerceAtMost(chapters.lastIndex)
    return chapters.subList(0, limit + 1)
}

/**
 * Returns ONLY highlights for [ebookId] whose chapterIndex <= [currentChapterIndex].
 */
fun filterHighlightsUpToChapter(
    highlights: List<EbookHighlight>,
    ebookId: String,
    currentChapterIndex: Int
): List<EbookHighlight> {
    if (ebookId.isBlank() || currentChapterIndex < 0) return emptyList()
    return highlights.filter { hl ->
        hl.ebookId == ebookId && hl.chapterIndex in 0..currentChapterIndex
    }.sortedBy { it.chapterIndex }
}

/**
 * Returns ONLY audiobook bookmarks at or before ([currentTrackIndex], [currentPositionMs]).
 */
fun filterBookmarksUpToPosition(
    bookmarks: List<Bookmark>,
    currentTrackIndex: Int,
    currentPositionMs: Long
): List<Bookmark> {
    val safeTrack = currentTrackIndex.coerceAtLeast(0)
    val safePos = currentPositionMs.coerceAtLeast(0L)
    return bookmarks.filter { bm ->
        bm.trackIndex < safeTrack || (bm.trackIndex == safeTrack && bm.positionMs <= safePos)
    }.sortedWith(compareBy<Bookmark> { it.trackIndex }.thenBy { it.positionMs })
}

/**
 * Returns ONLY audiobook chapters that have started at or before ([currentTrackIndex], [currentPositionMs]).
 */
fun filterAudioChaptersUpToPosition(
    chapters: List<Chapter>,
    currentTrackIndex: Int,
    currentPositionMs: Long
): List<Chapter> {
    val safeTrack = currentTrackIndex.coerceAtLeast(0)
    val safePos = currentPositionMs.coerceAtLeast(0L)
    return chapters.filter { ch ->
        ch.trackIndex < safeTrack || (ch.trackIndex == safeTrack && ch.startMs <= safePos)
    }
}

/**
 * Unified spoiler-free series lookup: finds ONLY books strictly BEFORE [currentItemId]
 * in the same series using the app's unified series order (manual -> AI -> title number -> natural sort).
 * Never returns the current book or any book at or after the current book's position.
 */
fun findEarlierBooksInSeries(
    currentItemId: String,
    currentRawSeries: String,
    currentTitle: String,
    audiobooks: List<Audiobook>,
    ebooks: List<Ebook>,
    customMetaMap: Map<String, CustomBookMeta>
): Pair<String, List<EarlierSeriesBookInfo>> {
    val effectiveSeries = resolveEffectiveSeriesName(
        itemId = currentItemId,
        rawSeries = currentRawSeries,
        rawTitle = currentTitle,
        customMetaMap = customMetaMap
    )
    val targetKey = normalizeSeriesKey(effectiveSeries)
    if (targetKey.isBlank()) return "" to emptyList()

    val allCandidates = mutableListOf<EarlierSeriesBookInfo>()
    audiobooks.forEach { b ->
        val s = resolveEffectiveSeriesName(b.id, b.series, b.title, customMetaMap)
        if (normalizeSeriesKey(s) == targetKey) {
            allCandidates.add(
                EarlierSeriesBookInfo(
                    id = b.id,
                    title = b.title,
                    author = b.author,
                    isAudio = true,
                    order = resolveEffectiveSeriesOrder(b.id, b.title, customMetaMap)
                )
            )
        }
    }
    ebooks.forEach { eb ->
        val s = resolveEffectiveSeriesName(eb.id, "", eb.title, customMetaMap)
        if (normalizeSeriesKey(s) == targetKey) {
            allCandidates.add(
                EarlierSeriesBookInfo(
                    id = eb.id,
                    title = eb.title,
                    author = eb.author,
                    isAudio = false,
                    order = resolveEffectiveSeriesOrder(eb.id, eb.title, customMetaMap)
                )
            )
        }
    }

    val sorted = allCandidates.sortedWith { a, b ->
        compareBooksWithinSeries(a.id, a.title, b.id, b.title, customMetaMap)
    }
    val currentIdx = sorted.indexOfFirst { it.id == currentItemId }
    if (currentIdx <= 0) return effectiveSeries to emptyList()

    val currentOrder = sorted[currentIdx].order
    val earlier = sorted.subList(0, currentIdx).filter { candidate ->
        // Also guard against duplicate editions of the exact same book number (e.g., Audio + eBook of Book 2)
        val candOrder = candidate.order
        val sameOrder = currentOrder != null && candOrder != null && kotlin.math.abs(currentOrder - candOrder) < 1e-4
        val sameTitle = titlesLooselyMatch(candidate.title, currentTitle)
        !sameOrder && !sameTitle
    }
    return effectiveSeries to earlier
}

/**
 * For the Series Detail screen: returns ONLY books in [seriesKey] that are already FINISHED or READING,
 * sorted from Book 1 upward. Never includes UNREAD later books.
 */
fun findStartedOrFinishedBooksInSeries(
    seriesKey: String,
    audiobooks: List<Audiobook>,
    ebooks: List<Ebook>,
    customMetaMap: Map<String, CustomBookMeta>,
    audioStatusOf: (Audiobook) -> String,
    ebookStatusOf: (Ebook) -> String
): List<EarlierSeriesBookInfo> {
    val normKey = normalizeSeriesKey(seriesKey)
    if (normKey.isBlank()) return emptyList()

    val result = mutableListOf<EarlierSeriesBookInfo>()
    audiobooks.forEach { b ->
        val s = resolveEffectiveSeriesName(b.id, b.series, b.title, customMetaMap)
        if (normalizeSeriesKey(s) == normKey) {
            val st = audioStatusOf(b)
            if (st == "FINISHED" || st == "READING") {
                result.add(
                    EarlierSeriesBookInfo(
                        id = b.id,
                        title = b.title,
                        author = b.author,
                        isAudio = true,
                        order = resolveEffectiveSeriesOrder(b.id, b.title, customMetaMap)
                    )
                )
            }
        }
    }
    ebooks.forEach { eb ->
        val s = resolveEffectiveSeriesName(eb.id, "", eb.title, customMetaMap)
        if (normalizeSeriesKey(s) == normKey) {
            val st = ebookStatusOf(eb)
            if (st == "FINISHED" || st == "READING") {
                result.add(
                    EarlierSeriesBookInfo(
                        id = eb.id,
                        title = eb.title,
                        author = eb.author,
                        isAudio = false,
                        order = resolveEffectiveSeriesOrder(eb.id, eb.title, customMetaMap)
                    )
                )
            }
        }
    }

    return result.sortedWith { a, b ->
        compareBooksWithinSeries(a.id, a.title, b.id, b.title, customMetaMap)
    }
}

// =========================================================================
// OFFLINE PROPER-NOUN GLOSSARY EXTRACTOR (ZERO API KEY REQUIRED)
// =========================================================================

private val GLOSSARY_STOPWORDS = setOf(
    // Common sentence starters, pronouns, conjunctions, prepositions, fillers
    "the", "a", "an", "and", "or", "but", "nor", "so", "yet", "for", "of", "in", "on", "at", "to", "from", "by", "with",
    "into", "onto", "over", "under", "through", "about", "above", "below", "between", "among", "during", "before", "after",
    "since", "until", "while", "when", "where", "why", "how", "what", "which", "who", "whom", "whose", "that", "this",
    "these", "those", "there", "here", "then", "than", "now", "still", "just", "only", "even", "also", "too", "very",
    "more", "most", "much", "many", "some", "any", "every", "each", "either", "neither", "both", "all", "none", "no", "not",
    "yes", "well", "oh", "ah", "uh", "um", "hey", "hi", "hello", "please", "thank", "thanks", "sorry", "excuse", "maybe",
    "perhaps", "however", "therefore", "meanwhile", "suddenly", "finally", "eventually", "actually", "really", "simply",
    "quickly", "slowly", "quietly", "softly", "loudly", "nearly", "almost", "already", "always", "never", "often", "sometimes",
    "soon", "later", "today", "tomorrow", "yesterday", "tonight", "morning", "afternoon", "evening", "night",
    // Pronouns & verbs often capitalized at sentence start
    "i", "me", "my", "mine", "myself", "we", "us", "our", "ours", "you", "your", "yours", "he", "him", "his", "himself",
    "she", "her", "hers", "herself", "it", "its", "itself", "they", "them", "their", "theirs", "themselves",
    "is", "am", "are", "was", "were", "be", "been", "being", "have", "has", "had", "do", "does", "did", "will", "would",
    "shall", "should", "can", "could", "may", "might", "must", "let", "lets", "make", "made", "take", "took", "come", "came",
    "go", "went", "see", "saw", "look", "looked", "know", "knew", "think", "thought", "say", "said", "tell", "told", "ask",
    "asked", "give", "gave", "find", "found", "keep", "kept", "leave", "left", "feel", "felt", "seem", "seemed", "try", "tried",
    "wait", "stop", "listen", "watch", "remember", "forget", "nevertheless", "nonetheless", "besides", "instead", "otherwise",
    "though", "although", "because", "unless", "whether", "once", "twice", "again", "back", "away", "down", "up", "out", "off",
    "nothing", "something", "everything", "anything", "someone", "everyone", "anyone", "nobody", "somebody", "everybody",
    "one", "two", "three", "four", "five", "six", "seven", "eight", "nine", "ten", "first", "second", "third", "last", "next",
    "other", "another", "such", "own", "same", "new", "old", "good", "bad", "great", "little", "big", "small", "long", "short",
    "right", "left", "high", "low", "dark", "light", "true", "false", "sure", "fine", "okay", "ok", "god", "gods", "lord", "lady",
    "sir", "madam", "miss", "mister", "mr", "mrs", "ms", "dr", "professor", "captain", "king", "queen", "prince", "princess",
    // Book structural terms, days, months, roman numerals
    "chapter", "prologue", "epilogue", "interlude", "part", "book", "volume", "section", "contents", "preface", "foreword",
    "introduction", "afterword", "acknowledgments", "appendix", "glossary", "index", "copyright", "edition", "published",
    "monday", "tuesday", "wednesday", "thursday", "friday", "saturday", "sunday",
    "january", "february", "march", "april", "may", "june", "july", "august", "september", "october", "november", "december",
    "ii", "iii", "iv", "vi", "vii", "viii", "ix", "xi", "xii", "xiii", "xiv", "xv"
)

private val PROPER_NOUN_PHRASE_REGEX = Regex(
    """\b([A-Z][a-z'’-]{2,}(?:\s+(?:(?:of|the|de|la|du|van|von)\s+)?[A-Z][a-z'’-]{2,}){0,2})\b"""
)

private val SENTENCE_SPLIT_REGEX = Regex("""(?<=[.!?…])\s+|\n+""")

private data class GlossaryAccumulator(
    var displayTerm: String,
    var totalMentions: Int = 0,
    var midSentenceMentions: Int = 0,
    var firstSeenChapterIndex: Int = Int.MAX_VALUE,
    var firstSeenLabel: String = "",
    val contextLines: MutableList<String> = mutableListOf()
)

private fun isSentenceStartMatch(sentence: String, matchStartIndex: Int): Boolean {
    if (matchStartIndex <= 0) return true
    val prefix = sentence.substring(0, matchStartIndex).trim()
    if (prefix.isEmpty()) return true
    // Leading quotation marks, dashes, bullets, or opening parens before the first word
    return prefix.all { ch -> ch == '"' || ch == '\'' || ch == '“' || ch == '”' || ch == '‘' || ch == '’' || ch == '—' || ch == '-' || ch == '(' || ch == '[' || ch == '•' }
}

private fun cleanProperNounCandidate(raw: String): String {
    var s = raw.trim()
        .replace('’', '\'')
        .removeSuffix("'s")
        .removeSuffix("'S")
        .trim('\'', '"', '.', ',', ';', ':', '-', '—')
    // Strip trailing connector if somehow captured
    s = s.replace(Regex("\\s+"), " ").trim()
    return s
}

private fun isValidGlossaryTerm(term: String): Boolean {
    if (term.length < 3 || term.length > 42) return false
    val words = term.split(' ')
    if (words.size == 1) {
        val lower = term.lowercase(Locale.ROOT)
        if (lower in GLOSSARY_STOPWORDS) return false
        if (term.all { it.isUpperCase() } && term.length <= 4) return false // Ignore ALL-CAPS noise like "THE", "STOP"
        return true
    }
    // Multi-word phrase: reject if ALL content words are stopwords
    val nonStopWords = words.count { it.lowercase(Locale.ROOT) !in GLOSSARY_STOPWORDS }
    if (nonStopWords == 0) return false
    // Reject phrases starting with a stopword like "The Next" or "Then Kaladin"
    if (words.first().lowercase(Locale.ROOT) in GLOSSARY_STOPWORDS) return false
    return true
}

private fun formatContextSnippet(sentence: String, term: String): String {
    val clean = sentence.replace(Regex("\\s+"), " ").trim()
    if (clean.length <= 135) return clean
    val idx = clean.indexOf(term, ignoreCase = true)
    if (idx < 0) return clean.take(132).trimEnd() + "…"
    val start = (idx - 42).coerceAtLeast(0)
    val end = (idx + term.length + 78).coerceAtMost(clean.length)
    val prefix = if (start > 0) "…" else ""
    val suffix = if (end < clean.length) "…" else ""
    return prefix + clean.substring(start, end).trim() + suffix
}

/**
 * Extracts recurring characters, places, and notable proper nouns strictly from chapters
 * 0..[maxChapterIndex]. Designed to run on Dispatchers.Default.
 */
fun extractOfflineGlossaryFromChapters(
    chapters: List<EbookChapter>,
    maxChapterIndex: Int,
    maxEntries: Int = 35
): List<GlossaryEntry> {
    val allowedChapters = filterEbookChaptersUpTo(chapters, maxChapterIndex)
    if (allowedChapters.isEmpty()) return emptyList()

    val accumulators = LinkedHashMap<String, GlossaryAccumulator>()

    for (chapter in allowedChapters) {
        val body = chapter.bodyText
        if (body.isBlank()) continue
        val chapterLabel = chapter.title.trim().ifBlank { "Chapter ${chapter.index + 1}" }
        val sentences = SENTENCE_SPLIT_REGEX.split(body)
        for (rawSentence in sentences) {
            val sentence = rawSentence.trim()
            if (sentence.length < 4) continue
            for (match in PROPER_NOUN_PHRASE_REGEX.findAll(sentence)) {
                val candidate = cleanProperNounCandidate(match.groupValues[1])
                if (!isValidGlossaryTerm(candidate)) continue
                val key = candidate.lowercase(Locale.ROOT)
                val isStart = isSentenceStartMatch(sentence, match.range.first)

                val acc = accumulators.getOrPut(key) {
                    GlossaryAccumulator(
                        displayTerm = candidate,
                        firstSeenChapterIndex = chapter.index,
                        firstSeenLabel = chapterLabel
                    )
                }
                acc.totalMentions++
                if (!isStart || candidate.contains(' ')) {
                    acc.midSentenceMentions++
                }
                if (chapter.index < acc.firstSeenChapterIndex) {
                    acc.firstSeenChapterIndex = chapter.index
                    acc.firstSeenLabel = chapterLabel
                }
                if (acc.contextLines.size < 2 && sentence.length >= 20) {
                    val snippet = formatContextSnippet(sentence, candidate)
                    if (acc.contextLines.none { it.equals(snippet, ignoreCase = true) }) {
                        acc.contextLines.add(snippet)
                    }
                }
            }
        }
    }

    // Keep recurring proper nouns (>= 2 mentions) that appear mid-sentence at least once
    // (or are multi-word proper nouns), preventing false-positive sentence-starting common words.
    val filtered = accumulators.values.filter { acc ->
        acc.totalMentions >= 2 && acc.midSentenceMentions >= 1
    }

    // Fallback: if a very short early chapter has no >=2 recurring terms yet, allow strong mid-sentence proper nouns
    val effective = filtered.ifEmpty {
        accumulators.values.filter { acc -> acc.midSentenceMentions >= 1 }
    }

    return effective
        .sortedWith(
            compareByDescending<GlossaryAccumulator> { it.totalMentions }
                .thenBy { it.firstSeenChapterIndex }
                .thenComparator { a, b -> compareNatural(a.displayTerm, b.displayTerm) }
        )
        .take(maxEntries)
        .map { acc ->
            GlossaryEntry(
                term = acc.displayTerm,
                mentionCount = acc.totalMentions,
                firstSeenChapterIndex = acc.firstSeenChapterIndex,
                firstSeenLabel = acc.firstSeenLabel,
                contextLines = acc.contextLines.toList()
            )
        }
}

/**
 * Extracts recurring terms/names for Audiobooks strictly from chapter titles already heard
 * and bookmarks/notes at or before the current playback position.
 */
fun extractOfflineGlossaryFromAudioSources(
    heardChapters: List<Chapter>,
    bookmarksUpToNow: List<Bookmark>,
    maxEntries: Int = 30
): List<GlossaryEntry> {
    if (heardChapters.isEmpty() && bookmarksUpToNow.isEmpty()) return emptyList()

    val accumulators = LinkedHashMap<String, GlossaryAccumulator>()

    fun ingestText(text: String, orderIdx: Int, label: String, allowStartWord: Boolean) {
        val clean = text.trim()
        if (clean.length < 3) return
        for (match in PROPER_NOUN_PHRASE_REGEX.findAll(clean)) {
            val candidate = cleanProperNounCandidate(match.groupValues[1])
            if (!isValidGlossaryTerm(candidate)) continue
            val key = candidate.lowercase(Locale.ROOT)
            val isStart = isSentenceStartMatch(clean, match.range.first)

            val acc = accumulators.getOrPut(key) {
                GlossaryAccumulator(
                    displayTerm = candidate,
                    firstSeenChapterIndex = orderIdx,
                    firstSeenLabel = label
                )
            }
            acc.totalMentions++
            if (allowStartWord || !isStart || candidate.contains(' ')) {
                acc.midSentenceMentions++
            }
            if (orderIdx < acc.firstSeenChapterIndex) {
                acc.firstSeenChapterIndex = orderIdx
                acc.firstSeenLabel = label
            }
            if (acc.contextLines.size < 2) {
                val snippet = formatContextSnippet(clean, candidate)
                if (acc.contextLines.none { it.equals(snippet, ignoreCase = true) }) {
                    acc.contextLines.add(snippet)
                }
            }
        }
    }

    heardChapters.forEachIndexed { idx, ch ->
        val label = ch.title.trim().ifBlank { "Chapter ${idx + 1}" }
        ingestText(label, idx, label, allowStartWord = true)
    }

    bookmarksUpToNow.forEachIndexed { idx, bm ->
        val label = bm.chapterTitle.trim().ifBlank { "Bookmark ${idx + 1}" }
        if (bm.note.isNotBlank()) {
            ingestText(bm.note, idx, label, allowStartWord = true)
        }
    }

    return accumulators.values
        .filter { it.midSentenceMentions >= 1 }
        .sortedWith(
            compareByDescending<GlossaryAccumulator> { it.totalMentions }
                .thenBy { it.firstSeenChapterIndex }
                .thenComparator { a, b -> compareNatural(a.displayTerm, b.displayTerm) }
        )
        .take(maxEntries)
        .map { acc ->
            GlossaryEntry(
                term = acc.displayTerm,
                mentionCount = acc.totalMentions,
                firstSeenChapterIndex = acc.firstSeenChapterIndex,
                firstSeenLabel = acc.firstSeenLabel,
                contextLines = acc.contextLines.toList()
            )
        }
}

/**
 * Combines offline glossary lists across multiple started/finished books in a series.
 */
fun mergeGlossaryEntryLists(
    lists: List<List<GlossaryEntry>>,
    maxEntries: Int = 40
): List<GlossaryEntry> {
    val merged = LinkedHashMap<String, GlossaryAccumulator>()
    lists.forEachIndexed { bookIdx, entries ->
        for (entry in entries) {
            val key = entry.term.lowercase(Locale.ROOT)
            val acc = merged.getOrPut(key) {
                GlossaryAccumulator(
                    displayTerm = entry.term,
                    firstSeenChapterIndex = bookIdx * 10_000 + entry.firstSeenChapterIndex,
                    firstSeenLabel = entry.firstSeenLabel
                )
            }
            acc.totalMentions += entry.mentionCount
            acc.midSentenceMentions += entry.mentionCount
            for (line in entry.contextLines) {
                if (acc.contextLines.size < 2 && acc.contextLines.none { it.equals(line, ignoreCase = true) }) {
                    acc.contextLines.add(line)
                }
            }
        }
    }
    return merged.values
        .sortedWith(
            compareByDescending<GlossaryAccumulator> { it.totalMentions }
                .thenBy { it.firstSeenChapterIndex }
                .thenComparator { a, b -> compareNatural(a.displayTerm, b.displayTerm) }
        )
        .take(maxEntries)
        .map { acc ->
            GlossaryEntry(
                term = acc.displayTerm,
                mentionCount = acc.totalMentions,
                firstSeenChapterIndex = acc.firstSeenChapterIndex,
                firstSeenLabel = acc.firstSeenLabel,
                contextLines = acc.contextLines.toList()
            )
        }
}

// =========================================================================
// SPOILER-FREE AI RECAP PROMPT BUILDERS (SAFE 24,000 CHAR CAP)
// =========================================================================

/**
 * Builds a strictly spoiler-free prompt for "This Book So Far", capped safely to [maxChars].
 * Only accepts chapters, highlights, and bookmarks ALREADY filtered up to the user's current spot.
 */
fun buildSpoilerFreeBookRecapPrompt(
    bookTitle: String,
    bookAuthor: String,
    seriesName: String,
    currentLocationLabel: String,
    readChapters: List<EbookChapter>,
    audioHeardChapterTitles: List<String>,
    storyNotesUpToNow: List<StoryNoteEntry>,
    maxChars: Int = MAX_RECAP_PROMPT_CHARS
): String {
    val header = buildString {
        append("You are a careful, spoiler-free reading companion.\n")
        append("Write a concise \"Previously in $bookTitle...\" recap covering ONLY what has happened UP TO the reader's current spot ($currentLocationLabel).\n")
        append("CRITICAL SPOILER RULE: NEVER mention, hint at, or reveal ANY plot events, twists, deaths, character reveals, or endings that occur AFTER $currentLocationLabel. ")
        append("Base your recap strictly on the progress and excerpts provided below.\n")
        append("Format your response cleanly with:\n")
        append("1. Short summary paragraph (\"Previously in $bookTitle...\")\n")
        append("2. Key Plot Points So Far (3–6 concise bullet points)\n")
        append("3. Main Characters & Places So Far (3–6 concise bullet points)\n\n")
        append("Book: $bookTitle\n")
        if (bookAuthor.isNotBlank()) append("Author: $bookAuthor\n")
        if (seriesName.isNotBlank()) append("Series: $seriesName\n")
        append("Current Progress: $currentLocationLabel\n\n")
    }

    val sb = StringBuilder(header)
    val remainingBudget = (maxChars - sb.length - 120).coerceAtLeast(1_500)

    // Reserve up to ~3,500 chars for the user's own highlights, notes, and bookmarks
    val notesBudget = if (storyNotesUpToNow.isNotEmpty()) minOf(3_500, remainingBudget / 3) else 0
    if (storyNotesUpToNow.isNotEmpty() && notesBudget > 200) {
        sb.append("Reader's Highlights & Notes So Far:\n")
        var usedNotes = 0
        for (item in storyNotesUpToNow) {
            val line = buildString {
                append("- [${item.locationLabel}] ${item.text.take(260)}")
                if (item.note.isNotBlank()) append(" (Note: ${item.note.take(160)})")
                append("\n")
            }
            if (usedNotes + line.length > notesBudget) break
            sb.append(line)
            usedNotes += line.length
        }
        sb.append("\n")
    }

    if (audioHeardChapterTitles.isNotEmpty()) {
        sb.append("Chapters Already Heard:\n")
        val titlesBudget = minOf(3_000, (maxChars - sb.length - 80).coerceAtLeast(0))
        var used = 0
        for (title in audioHeardChapterTitles) {
            val line = "- $title\n"
            if (used + line.length > titlesBudget) break
            sb.append(line)
            used += line.length
        }
        sb.append("\n")
    }

    if (readChapters.isNotEmpty()) {
        val textBudget = (maxChars - sb.length - 60).coerceAtLeast(0)
        if (textBudget > 300) {
            sb.append("Chapter Excerpts Read So Far:\n")
            val perChapterBudget = (textBudget / readChapters.size.coerceAtLeast(1)).coerceIn(300, 3_200)
            for (ch in readChapters) {
                if (sb.length >= maxChars - 80) break
                val title = ch.title.trim().ifBlank { "Chapter ${ch.index + 1}" }
                val cleanBody = ch.bodyText.replace(Regex("\\s+"), " ").trim()
                if (cleanBody.isEmpty()) continue
                val excerpt = if (cleanBody.length <= perChapterBudget) {
                    cleanBody
                } else {
                    val headLen = (perChapterBudget * 0.62).toInt().coerceAtLeast(150)
                    val tailLen = (perChapterBudget - headLen - 8).coerceAtLeast(80)
                    cleanBody.take(headLen).trimEnd() + " [...] " + cleanBody.takeLast(tailLen).trimStart()
                }
                val chunk = "### $title\n$excerpt\n\n"
                if (sb.length + chunk.length > maxChars) {
                    val room = (maxChars - sb.length).coerceAtLeast(0)
                    if (room > 60) sb.append(chunk.take(room))
                    break
                }
                sb.append(chunk)
            }
        }
    }

    return sb.toString().take(maxChars)
}

/**
 * Builds a strictly spoiler-free prompt for "Previous Books in Series", capped safely to [maxChars].
 * Only includes [earlierBooks] strictly BEFORE the current/upcoming book.
 */
fun buildSpoilerFreeSeriesRecapPrompt(
    seriesName: String,
    upcomingOrCurrentBookTitle: String?,
    earlierBooks: List<EarlierSeriesBookInfo>,
    earlierCachedRecaps: List<CachedRecapEntry>,
    earlierNotes: List<StoryNoteEntry>,
    maxChars: Int = MAX_RECAP_PROMPT_CHARS
): String {
    val sb = StringBuilder()
    sb.append("You are a careful, spoiler-free reading companion.\n")
    sb.append("Write a concise \"Previously in $seriesName...\" series catch-up covering ONLY the earlier books listed below.\n")
    if (!upcomingOrCurrentBookTitle.isNullOrBlank()) {
        sb.append("CRITICAL SPOILER RULE: The reader is about to read or is currently reading \"$upcomingOrCurrentBookTitle\". ")
        sb.append("NEVER reveal, hint at, or spoil ANY events from \"$upcomingOrCurrentBookTitle\" or any later books in the series!\n")
    } else {
        sb.append("CRITICAL SPOILER RULE: NEVER reveal, hint at, or spoil ANY events from later unread books not listed below!\n")
    }
    sb.append("Format your response cleanly with:\n")
    sb.append("1. Short overview (\"Previously in $seriesName...\")\n")
    sb.append("2. Key Plot Points from Earlier Books (4–7 concise bullet points)\n")
    sb.append("3. Main Characters & Relationships to Remember (4–7 concise bullet points)\n\n")

    sb.append("Series: $seriesName\n")
    sb.append("Earlier Books Covered (in reading order):\n")
    earlierBooks.forEach { b ->
        val numLabel = formatBookNumberLabel(b.order).ifBlank { "Earlier Book" }
        sb.append("- $numLabel: ${b.title} by ${b.author}\n")
    }
    sb.append("\n")

    if (earlierCachedRecaps.isNotEmpty()) {
        sb.append("Previously Saved Book Recaps:\n")
        for (recap in earlierCachedRecaps) {
            val block = "### ${recap.title}\n${recap.recapText.take(2_500)}\n\n"
            if (sb.length + block.length > maxChars - 3_000) break
            sb.append(block)
        }
    }

    if (earlierNotes.isNotEmpty()) {
        sb.append("Reader's Highlights & Notes from Earlier Books:\n")
        for (item in earlierNotes) {
            val line = buildString {
                append("- [${item.sourceBookTitle} • ${item.locationLabel}] ${item.text.take(240)}")
                if (item.note.isNotBlank()) append(" (Note: ${item.note.take(150)})")
                append("\n")
            }
            if (sb.length + line.length > maxChars) break
            sb.append(line)
        }
    }

    return sb.toString().take(maxChars)
}
