package com.example.audiobook

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

/**
 * Per-book custom & AI metadata stored inside library.json under "customMeta",
 * keyed by Audiobook.id or Ebook.id.
 *
 * Manual user overrides (customSeries / seriesOrder / excludeFromSeries) always take
 * strict priority over AI suggestions (aiSeries / aiSeriesOrder) and embedded metadata.
 */
data class CustomBookMeta(
    val customSeries: String = "",
    val seriesOrder: Double? = null,
    val tags: List<String> = emptyList(),
    val aiSeries: String = "",
    val aiSeriesOrder: Double? = null,
    val excludeFromSeries: Boolean = false
) {
    fun isEmpty(): Boolean =
        customSeries.isBlank() &&
            seriesOrder == null &&
            tags.isEmpty() &&
            aiSeries.isBlank() &&
            aiSeriesOrder == null &&
            !excludeFromSeries

    fun hasManualSeriesOverride(): Boolean =
        customSeries.isNotBlank() || seriesOrder != null || excludeFromSeries
}

/**
 * Known book entry in a series catalog (stored in library.json under "seriesCatalog"),
 * used to display unowned / missing books in their numbered order with a "Get" button.
 */
data class SeriesCatalogEntry(
    val bookNumber: Double? = null,
    val title: String,
    val author: String = ""
)

/**
 * Collapsed Audible-style Series card model for either the Audio or eBook shelf.
 */
data class CollapsedSeriesGroup<T>(
    val seriesKey: String,
    val seriesName: String,
    val ownedItems: List<T>,
    val featuredItem: T,
    val featuredItemTitle: String,
    val featuredBookNumber: Double?,
    val author: String,
    val ownedCount: Int,
    val totalKnownCount: Int,
    val isCrossShelf: Boolean
)

/**
 * Unified row model inside the dedicated Series Detail screen (merges owned + missing books).
 */
sealed class SeriesDetailRow {
    abstract val bookNumber: Double?
    abstract val sortTitle: String

    data class OwnedAudio(
        val book: Audiobook,
        override val bookNumber: Double?
    ) : SeriesDetailRow() {
        override val sortTitle: String get() = book.title
    }

    data class OwnedEbook(
        val ebook: Ebook,
        override val bookNumber: Double?
    ) : SeriesDetailRow() {
        override val sortTitle: String get() = ebook.title
    }

    data class Missing(
        val entry: SeriesCatalogEntry
    ) : SeriesDetailRow() {
        override val bookNumber: Double? get() = entry.bookNumber
        override val sortTitle: String get() = entry.title
    }
}

fun normalizeSeriesKey(name: String): String {
    return name.trim().replace(Regex("\\s+"), " ").lowercase(Locale.ROOT)
}

/**
 * Normalizes custom tags: trims whitespace, collapses internal whitespace,
 * drops empty entries, and deduplicates case-insensitively while preserving
 * the first occurrence's display casing.
 */
fun normalizeBookTags(rawTags: List<String>): List<String> {
    val seenLower = LinkedHashSet<String>()
    val result = mutableListOf<String>()
    for (raw in rawTags) {
        val cleaned = raw.trim().replace(Regex("\\s+"), " ")
        if (cleaned.isEmpty()) continue
        val key = cleaned.lowercase(Locale.ROOT)
        if (seenLower.add(key)) {
            result.add(cleaned)
        }
    }
    return result
}

fun normalizeCustomBookMeta(meta: CustomBookMeta): CustomBookMeta {
    val cleanSeries = meta.customSeries.trim().replace(Regex("\\s+"), " ")
    val cleanOrder = meta.seriesOrder?.takeIf { !it.isNaN() && !it.isInfinite() && it >= 0.0 }
    val cleanTags = normalizeBookTags(meta.tags)
    val cleanAiSeries = meta.aiSeries.trim().replace(Regex("\\s+"), " ")
    val cleanAiOrder = meta.aiSeriesOrder?.takeIf { !it.isNaN() && !it.isInfinite() && it >= 0.0 }
    val cleanExclude = meta.excludeFromSeries && cleanSeries.isEmpty()
    return CustomBookMeta(
        customSeries = cleanSeries,
        seriesOrder = cleanOrder,
        tags = cleanTags,
        aiSeries = cleanAiSeries,
        aiSeriesOrder = cleanAiOrder,
        excludeFromSeries = cleanExclude
    )
}

fun parseSeriesOrderInput(raw: String): Double? {
    val trimmed = raw.trim().replace(',', '.')
    if (trimmed.isEmpty()) return null
    val parsed = trimmed.toDoubleOrNull() ?: return null
    if (parsed.isNaN() || parsed.isInfinite() || parsed < 0.0) return null
    return parsed
}

fun formatSeriesOrderNumber(order: Double?): String {
    if (order == null || order.isNaN() || order.isInfinite()) return ""
    val asLong = order.toLong()
    return if (abs(order - asLong.toDouble()) < 1e-6) {
        asLong.toString()
    } else {
        String.format(Locale.US, "%.3f", order).trimEnd('0').trimEnd('.')
    }
}

fun formatSeriesOrderBadge(order: Double?): String {
    val num = formatSeriesOrderNumber(order)
    return if (num.isNotEmpty()) "#$num" else ""
}

fun formatBookNumberLabel(order: Double?): String {
    val num = formatSeriesOrderNumber(order)
    return if (num.isNotEmpty()) "Book $num" else ""
}

fun formatSeriesCountLabel(ownedCount: Int, totalKnownCount: Int): String {
    return if (totalKnownCount > ownedCount) {
        "$ownedCount of $totalKnownCount titles"
    } else {
        if (ownedCount == 1) "1 title" else "$ownedCount titles"
    }
}

fun customBookMetaMapToJson(metaMap: Map<String, CustomBookMeta>): JSONObject {
    val root = JSONObject()
    for ((id, rawMeta) in metaMap) {
        val cleanId = id.trim()
        if (cleanId.isEmpty()) continue
        val meta = normalizeCustomBookMeta(rawMeta)
        if (meta.isEmpty()) continue
        val entry = JSONObject()
        if (meta.customSeries.isNotEmpty()) {
            entry.put("customSeries", meta.customSeries)
        }
        if (meta.seriesOrder != null) {
            entry.put("seriesOrder", meta.seriesOrder)
        }
        if (meta.tags.isNotEmpty()) {
            val tagsArr = JSONArray()
            meta.tags.forEach { tagsArr.put(it) }
            entry.put("tags", tagsArr)
        }
        if (meta.aiSeries.isNotEmpty()) {
            entry.put("aiSeries", meta.aiSeries)
        }
        if (meta.aiSeriesOrder != null) {
            entry.put("aiSeriesOrder", meta.aiSeriesOrder)
        }
        if (meta.excludeFromSeries) {
            entry.put("excludeFromSeries", true)
        }
        root.put(cleanId, entry)
    }
    return root
}

fun customBookMetaMapFromJson(root: JSONObject?): Map<String, CustomBookMeta> {
    if (root == null) return emptyMap()
    val result = LinkedHashMap<String, CustomBookMeta>()
    val keys = root.keys()
    while (keys.hasNext()) {
        val id = keys.next()
        val entry = root.optJSONObject(id) ?: continue
        val customSeries = entry.optString("customSeries", "").trim()
        val seriesOrder = if (entry.has("seriesOrder") && !entry.isNull("seriesOrder")) {
            val v = entry.optDouble("seriesOrder", Double.NaN)
            if (!v.isNaN() && !v.isInfinite() && v >= 0.0) v else null
        } else {
            null
        }
        val aiSeries = entry.optString("aiSeries", "").trim()
        val aiSeriesOrder = if (entry.has("aiSeriesOrder") && !entry.isNull("aiSeriesOrder")) {
            val v = entry.optDouble("aiSeriesOrder", Double.NaN)
            if (!v.isNaN() && !v.isInfinite() && v >= 0.0) v else null
        } else {
            null
        }
        val excludeFromSeries = entry.optBoolean("excludeFromSeries", false)
        val tagsArr = entry.optJSONArray("tags")
        val rawTags = mutableListOf<String>()
        if (tagsArr != null) {
            for (i in 0 until tagsArr.length()) {
                val t = tagsArr.optString(i, "")
                if (t.isNotBlank()) rawTags.add(t)
            }
        }
        val normalized = normalizeCustomBookMeta(
            CustomBookMeta(
                customSeries = customSeries,
                seriesOrder = seriesOrder,
                tags = rawTags,
                aiSeries = aiSeries,
                aiSeriesOrder = aiSeriesOrder,
                excludeFromSeries = excludeFromSeries
            )
        )
        if (!normalized.isEmpty()) {
            result[id] = normalized
        }
    }
    return result
}

fun seriesCatalogToJson(catalog: Map<String, List<SeriesCatalogEntry>>): JSONObject {
    val root = JSONObject()
    for ((rawKey, entries) in catalog) {
        val key = normalizeSeriesKey(rawKey)
        if (key.isEmpty() || entries.isEmpty()) continue
        val arr = JSONArray()
        entries.forEach { entry ->
            val cleanTitle = entry.title.trim()
            if (cleanTitle.isNotEmpty()) {
                val obj = JSONObject()
                if (entry.bookNumber != null && !entry.bookNumber.isNaN() && !entry.bookNumber.isInfinite()) {
                    obj.put("bookNumber", entry.bookNumber)
                }
                obj.put("title", cleanTitle)
                obj.put("author", entry.author.trim())
                arr.put(obj)
            }
        }
        if (arr.length() > 0) {
            root.put(key, arr)
        }
    }
    return root
}

fun seriesCatalogFromJson(root: JSONObject?): Map<String, List<SeriesCatalogEntry>> {
    if (root == null) return emptyMap()
    val result = LinkedHashMap<String, List<SeriesCatalogEntry>>()
    val keys = root.keys()
    while (keys.hasNext()) {
        val rawKey = keys.next()
        val key = normalizeSeriesKey(rawKey)
        if (key.isEmpty()) continue
        val arr = root.optJSONArray(rawKey) ?: continue
        val list = mutableListOf<SeriesCatalogEntry>()
        for (i in 0 until arr.length()) {
            val obj = arr.optJSONObject(i) ?: continue
            val title = obj.optString("title", "").trim()
            if (title.isEmpty()) continue
            val author = obj.optString("author", "").trim()
            val num = if (obj.has("bookNumber") && !obj.isNull("bookNumber")) {
                val v = obj.optDouble("bookNumber", Double.NaN)
                if (!v.isNaN() && !v.isInfinite() && v >= 0.0) v else null
            } else {
                null
            }
            list.add(SeriesCatalogEntry(bookNumber = num, title = title, author = author))
        }
        if (list.isNotEmpty()) {
            result[key] = list.sortedWith(compareBy<SeriesCatalogEntry> { it.bookNumber ?: Double.MAX_VALUE }
                .thenComparator { a, b -> compareNatural(a.title, b.title) })
        }
    }
    return result
}

/**
 * Loose title-only hint used ONLY as placeholder text inside the Edit Series dialog
 * (NOT used to dump standalone books into the Series filter).
 */
fun inferFallbackSeriesName(rawSeries: String, rawTitle: String): String {
    if (rawSeries.isNotBlank()) return rawSeries.trim()
    val cleanTitle = rawTitle.trim()

    val bookNumMatch = Regex("(?i)^(.+?)(?:[:,\\-—]|\\s+)\\s*(?:book|vol\\.?|volume|part|#)\\s*\\d+(?:\\.\\d+)?")
        .find(cleanTitle)
    if (bookNumMatch != null) {
        val prefix = bookNumMatch.groupValues[1].trim()
        if (prefix.length in 3..45) return prefix
    }

    val colonPrefix = cleanTitle.substringBefore(':', "").trim()
    if (colonPrefix.length in 3..38 && colonPrefix != cleanTitle) {
        return colonPrefix
    }
    val dashPrefix = cleanTitle.substringBefore(" - ", "").trim()
    if (dashPrefix.length in 3..38 && dashPrefix != cleanTitle) {
        return dashPrefix
    }
    return ""
}

/**
 * Extracts a numeric order from a title (supports decimals like "Book 1.5", "#2", "Vol. 3").
 */
fun extractTitleSeriesOrderNumber(title: String): Double? {
    val explicit = Regex("(?i)(?:book|vol\\.?|volume|part|#|no\\.?)\\s*(\\d+(?:\\.\\d+)?)").find(title)
    explicit?.groupValues?.getOrNull(1)?.toDoubleOrNull()?.let { return it }
    return null
}

/**
 * Strict series resolution for the Series shelf, collapsed Series cards, and "Next in series".
 * Only returns a series name when the book actually belongs to a series:
 *   1) Manual user customSeries (top priority)
 *   2) AI-detected aiSeries
 *   3) Explicit embedded/folder metadata (rawSeries)
 * Never guesses standalone books by author count or generic title punctuation.
 * Respects explicit user removal (`excludeFromSeries == true`).
 */
fun resolveEffectiveSeriesName(
    itemId: String,
    rawSeries: String,
    rawTitle: String,
    customMetaMap: Map<String, CustomBookMeta>
): String {
    val meta = customMetaMap[itemId]
    val manual = meta?.customSeries?.trim().orEmpty()
    if (manual.isNotEmpty()) return manual
    if (meta?.excludeFromSeries == true) return ""
    val ai = meta?.aiSeries?.trim().orEmpty()
    if (ai.isNotEmpty()) return ai
    return rawSeries.trim()
}

/**
 * Resolves the effective series order number:
 *   1) Manual seriesOrder (top priority)
 *   2) AI aiSeriesOrder
 *   3) Explicit number in title ("Book 2", "#1.5", etc.)
 */
fun resolveEffectiveSeriesOrder(
    itemId: String,
    rawTitle: String,
    customMetaMap: Map<String, CustomBookMeta>
): Double? {
    val meta = customMetaMap[itemId]
    val manual = meta?.seriesOrder
    if (manual != null && !manual.isNaN() && !manual.isInfinite()) return manual
    val ai = meta?.aiSeriesOrder
    if (ai != null && !ai.isNaN() && !ai.isInfinite()) return ai
    return extractTitleSeriesOrderNumber(rawTitle)
}

/**
 * Comparator for two items within the same series:
 * Manual seriesOrder -> AI seriesOrder -> title number ascending, then natural title sort.
 */
fun compareBooksWithinSeries(
    idA: String,
    titleA: String,
    idB: String,
    titleB: String,
    customMetaMap: Map<String, CustomBookMeta>
): Int {
    val manualA = customMetaMap[idA]?.seriesOrder
    val manualB = customMetaMap[idB]?.seriesOrder
    val orderA = resolveEffectiveSeriesOrder(idA, titleA, customMetaMap)
    val orderB = resolveEffectiveSeriesOrder(idB, titleB, customMetaMap)

    if (orderA != null && orderB != null) {
        val cmp = orderA.compareTo(orderB)
        if (cmp != 0) return cmp
        if (manualA != null && manualB == null) return -1
        if (manualA == null && manualB != null) return 1
    } else if (orderA != null) {
        return -1
    } else if (orderB != null) {
        return 1
    }
    return compareNatural(titleA, titleB)
}

/**
 * Finds the next Audiobook in the same effective series, prioritizing manual -> AI -> embedded series & order.
 */
fun findNextAudiobookInSeries(
    current: Audiobook,
    library: List<Audiobook>,
    customMetaMap: Map<String, CustomBookMeta>
): Audiobook? {
    val currentSeriesKey = normalizeSeriesKey(
        resolveEffectiveSeriesName(
            itemId = current.id,
            rawSeries = current.series,
            rawTitle = current.title,
            customMetaMap = customMetaMap
        )
    )
    if (currentSeriesKey.isBlank()) return null

    val seriesBooks = library.filter { candidate ->
        normalizeSeriesKey(
            resolveEffectiveSeriesName(
                itemId = candidate.id,
                rawSeries = candidate.series,
                rawTitle = candidate.title,
                customMetaMap = customMetaMap
            )
        ) == currentSeriesKey
    }
    if (seriesBooks.size < 2) return null

    val ordered = seriesBooks.sortedWith { a, b ->
        compareBooksWithinSeries(a.id, a.title, b.id, b.title, customMetaMap)
    }
    val idx = ordered.indexOfFirst { it.id == current.id }
    return if (idx in 0 until ordered.lastIndex) ordered[idx + 1] else null
}

/**
 * Returns lowercased series keys that contain at least one Audiobook AND at least one eBook.
 */
fun computeCrossShelfSeriesKeys(
    books: List<Audiobook>,
    ebooks: List<Ebook>,
    customMetaMap: Map<String, CustomBookMeta>
): Set<String> {
    return computeCrossShelfSeriesKeysFromItems(
        audioItems = books.map { Triple(it.id, it.series, it.title) },
        ebookItems = ebooks.map { it.id to it.title },
        customMetaMap = customMetaMap
    )
}

fun computeCrossShelfSeriesKeysFromItems(
    audioItems: List<Triple<String, String, String>>,
    ebookItems: List<Pair<String, String>>,
    customMetaMap: Map<String, CustomBookMeta>
): Set<String> {
    val audioSeries = audioItems.mapNotNull { (id, rawSeries, title) ->
        normalizeSeriesKey(resolveEffectiveSeriesName(id, rawSeries, title, customMetaMap))
            .takeIf { it.isNotBlank() }
    }.toSet()

    if (audioSeries.isEmpty()) return emptySet()

    val ebookSeries = ebookItems.mapNotNull { (id, title) ->
        normalizeSeriesKey(resolveEffectiveSeriesName(id, "", title, customMetaMap))
            .takeIf { it.isNotBlank() }
    }.toSet()

    return audioSeries.intersect(ebookSeries)
}

/**
 * Normalizes a book title for loose deduplication between owned books and cached seriesCatalog entries
 * (strips subtitles, articles, series/book numbers, and punctuation).
 */
fun normalizeTitleForSeriesMatch(rawTitle: String): String {
    var t = rawTitle.trim().lowercase(Locale.ROOT)
    // Remove parentheticals like "(Unabridged)" or "(Stormlight Archive, Book 1)"
    t = t.replace(Regex("\\([^)]*\\)"), " ")
    t = t.replace(Regex("\\[[^\\]]*]"), " ")
    // Remove explicit "book 1", "vol. 2", "#3", "part 4" markers
    t = t.replace(Regex("(?i)\\b(?:book|vol\\.?|volume|part|no\\.?)\\s*\\d+(?:\\.\\d+)?\\b"), " ")
    t = t.replace(Regex("#\\s*\\d+(?:\\.\\d+)?"), " ")
    // Strip subtitles after ":" or " - " if the leading part is meaningful
    val beforeColon = t.substringBefore(':').trim()
    if (beforeColon.length >= 4) t = beforeColon
    val beforeDash = t.substringBefore(" - ").trim()
    if (beforeDash.length >= 4) t = beforeDash
    // Strip non-alphanumeric characters
    t = t.replace(Regex("[^a-z0-9\\s]"), " ").replace(Regex("\\s+"), " ").trim()
    // Strip leading articles
    t = t.replace(Regex("^(?:the|a|an)\\s+"), "").trim()
    return t
}

fun titlesLooselyMatch(titleA: String, titleB: String): Boolean {
    val normA = normalizeTitleForSeriesMatch(titleA)
    val normB = normalizeTitleForSeriesMatch(titleB)
    if (normA.isEmpty() || normB.isEmpty()) return false
    if (normA == normB) return true
    if (normA.length >= 5 && normB.length >= 5 && (normA.contains(normB) || normB.contains(normA))) {
        return true
    }
    // Check strong token overlap (e.g., "Way of Kings" vs "Stormlight Archive Way of Kings")
    val wordsA = normA.split(' ').filter { it.length >= 3 }.toSet()
    val wordsB = normB.split(' ').filter { it.length >= 3 }.toSet()
    if (wordsA.size >= 2 && wordsB.size >= 2) {
        val smaller = minOf(wordsA.size, wordsB.size)
        val overlap = wordsA.intersect(wordsB).size
        if (overlap >= smaller) return true
    }
    return false
}

/**
 * Merges owned items in a series with known catalog books from [seriesCatalogEntries],
 * filtering out catalog items that loosely match an already-owned title (or exact bookNumber
 * when owned already covers that slot with a matching word) so owned books are never duplicated.
 */
fun mergeSeriesRowsWithCatalog(
    ownedRows: List<SeriesDetailRow>,
    catalogEntries: List<SeriesCatalogEntry>
): List<SeriesDetailRow> {
    val merged = ArrayList<SeriesDetailRow>(ownedRows.size + catalogEntries.size)
    merged.addAll(ownedRows)

    for (entry in catalogEntries) {
        val alreadyOwned = ownedRows.any { owned ->
            titlesLooselyMatch(owned.sortTitle, entry.title) ||
                (entry.bookNumber != null &&
                    owned.bookNumber != null &&
                    abs(entry.bookNumber - owned.bookNumber!!) < 1e-4)
        }
        if (!alreadyOwned) {
            merged.add(SeriesDetailRow.Missing(entry))
        }
    }

    return merged.sortedWith { a, b ->
        val numA = a.bookNumber
        val numB = b.bookNumber
        when {
            numA != null && numB != null -> {
                val cmp = numA.compareTo(numB)
                if (cmp != 0) cmp else compareNatural(a.sortTitle, b.sortTitle)
            }
            numA != null -> -1
            numB != null -> 1
            else -> compareNatural(a.sortTitle, b.sortTitle)
        }
    }
}

/**
 * Collapses a list of owned Audiobooks or eBooks into Audible-style Series groups.
 * Only items with a strict series name (manual, AI, or explicit embedded series) are included.
 * For each series, picks the currently active/in-progress book as featured cover/subtitle,
 * or falls back to the lowest-numbered owned book.
 */
fun <T> buildCollapsedSeriesGroups(
    items: List<T>,
    idOf: (T) -> String,
    titleOf: (T) -> String,
    authorOf: (T) -> String,
    rawSeriesOf: (T) -> String,
    statusOf: (T) -> String,
    activeItemId: String,
    customMetaMap: Map<String, CustomBookMeta>,
    seriesCatalog: Map<String, List<SeriesCatalogEntry>>,
    crossShelfKeys: Set<String>
): List<CollapsedSeriesGroup<T>> {
    val grouped = LinkedHashMap<String, MutableList<T>>()
    val displayNameByKey = LinkedHashMap<String, String>()

    // Prefer manual casing first, then AI casing, then embedded
    for (item in items) {
        val id = idOf(item)
        val effective = resolveEffectiveSeriesName(id, rawSeriesOf(item), titleOf(item), customMetaMap)
        if (effective.isBlank()) continue
        val key = normalizeSeriesKey(effective)
        grouped.getOrPut(key) { mutableListOf() }.add(item)
        val isManual = customMetaMap[id]?.customSeries?.isNotBlank() == true
        if (isManual || !displayNameByKey.containsKey(key)) {
            displayNameByKey[key] = effective
        }
    }

    val groups = mutableListOf<CollapsedSeriesGroup<T>>()
    for ((key, rawMembers) in grouped) {
        val sortedMembers = rawMembers.sortedWith { a, b ->
            compareBooksWithinSeries(idOf(a), titleOf(a), idOf(b), titleOf(b), customMetaMap)
        }
        val featured = sortedMembers.firstOrNull { idOf(it) == activeItemId && statusOf(it) == "READING" }
            ?: sortedMembers.firstOrNull { statusOf(it) == "READING" }
            ?: sortedMembers.first()

        val featuredId = idOf(featured)
        val featuredTitle = titleOf(featured)
        val featuredNum = resolveEffectiveSeriesOrder(featuredId, featuredTitle, customMetaMap)
        val author = authorOf(featured).takeIf { it.isNotBlank() && !it.equals("Unknown Author", true) }
            ?: sortedMembers.firstOrNull { authorOf(it).isNotBlank() && !authorOf(it).equals("Unknown Author", true) }?.let(authorOf)
            ?: authorOf(featured)

        val catalogEntries = seriesCatalog[key].orEmpty()
        val ownedPseudoRows = sortedMembers.map { m ->
            val num = resolveEffectiveSeriesOrder(idOf(m), titleOf(m), customMetaMap)
            SeriesDetailRow.Missing(SeriesCatalogEntry(bookNumber = num, title = titleOf(m), author = authorOf(m)))
        }
        val totalMergedCount = if (catalogEntries.isNotEmpty()) {
            mergeSeriesRowsWithCatalog(ownedPseudoRows, catalogEntries).size.coerceAtLeast(sortedMembers.size)
        } else {
            sortedMembers.size
        }

        groups.add(
            CollapsedSeriesGroup(
                seriesKey = key,
                seriesName = displayNameByKey[key] ?: key,
                ownedItems = sortedMembers,
                featuredItem = featured,
                featuredItemTitle = featuredTitle,
                featuredBookNumber = featuredNum,
                author = author,
                ownedCount = sortedMembers.size,
                totalKnownCount = totalMergedCount,
                isCrossShelf = crossShelfKeys.contains(key)
            )
        )
    }

    return groups.sortedWith { a, b -> compareNatural(a.seriesName, b.seriesName) }
}

/**
 * Collects all distinct series names across Audiobooks, eBooks, saved manual/AI metadata,
 * and seriesCatalog, preserving manual series casing first so quick-pick chips stay typo-free.
 */
fun collectAllKnownSeriesNames(
    books: List<Audiobook>,
    ebooks: List<Ebook>,
    customMetaMap: Map<String, CustomBookMeta>
): List<String> {
    val byLower = LinkedHashMap<String, String>()
    customMetaMap.values.forEach { meta ->
        val s = meta.customSeries.trim()
        if (s.isNotEmpty()) byLower.putIfAbsent(normalizeSeriesKey(s), s)
    }
    customMetaMap.values.forEach { meta ->
        val s = meta.aiSeries.trim()
        if (s.isNotEmpty()) byLower.putIfAbsent(normalizeSeriesKey(s), s)
    }
    books.forEach { b ->
        val s = resolveEffectiveSeriesName(b.id, b.series, b.title, customMetaMap)
        if (s.isNotEmpty()) byLower.putIfAbsent(normalizeSeriesKey(s), s)
    }
    ebooks.forEach { eb ->
        val s = resolveEffectiveSeriesName(eb.id, "", eb.title, customMetaMap)
        if (s.isNotEmpty()) byLower.putIfAbsent(normalizeSeriesKey(s), s)
    }
    return byLower.values.sortedWith { a, b -> compareNatural(a, b) }
}

/**
 * Collects all distinct user-created tags across the entire library (Audiobooks + eBooks).
 */
fun collectAllKnownTags(customMetaMap: Map<String, CustomBookMeta>): List<String> {
    val byLower = LinkedHashMap<String, String>()
    customMetaMap.values.forEach { meta ->
        meta.tags.forEach { raw ->
            val cleaned = raw.trim()
            if (cleaned.isNotEmpty()) {
                byLower.putIfAbsent(cleaned.lowercase(Locale.ROOT), cleaned)
            }
        }
    }
    return byLower.values.sortedWith { a, b -> compareNatural(a, b) }
}

/**
 * Checks whether an item has a given tag (case-insensitive).
 */
fun itemHasTag(
    itemId: String,
    tag: String,
    customMetaMap: Map<String, CustomBookMeta>
): Boolean {
    val target = tag.trim()
    if (target.isEmpty()) return false
    val tags = customMetaMap[itemId]?.tags ?: return false
    return tags.any { it.equals(target, ignoreCase = true) }
}
