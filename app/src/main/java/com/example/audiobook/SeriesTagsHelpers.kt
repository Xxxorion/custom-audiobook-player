package com.example.audiobook

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale
import kotlin.math.abs

/**
 * Per-book manual metadata stored inside library.json under "customMeta",
 * keyed by Audiobook.id or Ebook.id.
 */
data class CustomBookMeta(
    val customSeries: String = "",
    val seriesOrder: Double? = null,
    val tags: List<String> = emptyList()
) {
    fun isEmpty(): Boolean = customSeries.isBlank() && seriesOrder == null && tags.isEmpty()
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
    return CustomBookMeta(
        customSeries = cleanSeries,
        seriesOrder = cleanOrder,
        tags = cleanTags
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
        // Trim trailing zeroes cleanly (e.g., 1.50 -> 1.5)
        String.format(Locale.US, "%.3f", order).trimEnd('0').trimEnd('.')
    }
}

fun formatSeriesOrderBadge(order: Double?): String {
    val num = formatSeriesOrderNumber(order)
    return if (num.isNotEmpty()) "#$num" else ""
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
                tags = rawTags
            )
        )
        if (!normalized.isEmpty()) {
            result[id] = normalized
        }
    }
    return result
}

/**
 * Fallback series detection from embedded series metadata or book title/filename.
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
 * Resolves the effective series name for a book/eBook, giving manual customSeries top priority.
 */
fun resolveEffectiveSeriesName(
    itemId: String,
    rawSeries: String,
    rawTitle: String,
    customMetaMap: Map<String, CustomBookMeta>
): String {
    val manual = customMetaMap[itemId]?.customSeries?.trim().orEmpty()
    if (manual.isNotEmpty()) return manual
    return inferFallbackSeriesName(rawSeries, rawTitle)
}

/**
 * Resolves the effective series order number, giving manual seriesOrder top priority.
 */
fun resolveEffectiveSeriesOrder(
    itemId: String,
    rawTitle: String,
    customMetaMap: Map<String, CustomBookMeta>
): Double? {
    val manual = customMetaMap[itemId]?.seriesOrder
    if (manual != null && !manual.isNaN() && !manual.isInfinite()) return manual
    return extractTitleSeriesOrderNumber(rawTitle)
}

/**
 * Comparator for two items within the same series:
 * 1) Manual seriesOrder / extracted order number ascending (manual overrides title guessing;
 *    an item with a manual seriesOrder vs an item with only a title number still compares
 *    numerically so a novella with manual 1.5 slots cleanly between Book 1 and Book 2).
 * 2) If one has an order number and the other does not, the ordered item comes first.
 * 3) If effective orders are equal, manual seriesOrder takes slight precedence, then natural title sort.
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
    val orderA = manualA ?: extractTitleSeriesOrderNumber(titleA)
    val orderB = manualB ?: extractTitleSeriesOrderNumber(titleB)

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
 * Finds the next Audiobook in the same effective series, prioritizing manual customSeries & seriesOrder.
 */
fun findNextAudiobookInSeries(
    current: Audiobook,
    library: List<Audiobook>,
    customMetaMap: Map<String, CustomBookMeta>
): Audiobook? {
    val currentSeriesKey = resolveEffectiveSeriesName(
        itemId = current.id,
        rawSeries = current.series,
        rawTitle = current.title,
        customMetaMap = customMetaMap
    ).lowercase(Locale.ROOT)
    if (currentSeriesKey.isBlank()) return null

    val seriesBooks = library.filter { candidate ->
        resolveEffectiveSeriesName(
            itemId = candidate.id,
            rawSeries = candidate.series,
            rawTitle = candidate.title,
            customMetaMap = customMetaMap
        ).lowercase(Locale.ROOT) == currentSeriesKey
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
        resolveEffectiveSeriesName(id, rawSeries, title, customMetaMap)
            .lowercase(Locale.ROOT)
            .takeIf { it.isNotBlank() }
    }.toSet()

    if (audioSeries.isEmpty()) return emptySet()

    val ebookSeries = ebookItems.mapNotNull { (id, title) ->
        resolveEffectiveSeriesName(id, "", title, customMetaMap)
            .lowercase(Locale.ROOT)
            .takeIf { it.isNotBlank() }
    }.toSet()

    return audioSeries.intersect(ebookSeries)
}

/**
 * Collects all distinct series names across Audiobooks, eBooks, and saved manual metadata,
 * preserving manual series casing first so quick-pick chips stay clean and typo-free.
 */
fun collectAllKnownSeriesNames(
    books: List<Audiobook>,
    ebooks: List<Ebook>,
    customMetaMap: Map<String, CustomBookMeta>
): List<String> {
    val byLower = LinkedHashMap<String, String>()
    // 1) Manual custom series names first so user-preferred capitalization wins
    customMetaMap.values.forEach { meta ->
        val s = meta.customSeries.trim()
        if (s.isNotEmpty()) {
            byLower.putIfAbsent(s.lowercase(Locale.ROOT), s)
        }
    }
    // 2) Auto-detected series from Audiobooks
    books.forEach { b ->
        val s = resolveEffectiveSeriesName(b.id, b.series, b.title, customMetaMap)
        if (s.isNotEmpty()) {
            byLower.putIfAbsent(s.lowercase(Locale.ROOT), s)
        }
    }
    // 3) Auto-detected series from eBooks
    ebooks.forEach { eb ->
        val s = resolveEffectiveSeriesName(eb.id, "", eb.title, customMetaMap)
        if (s.isNotEmpty()) {
            byLower.putIfAbsent(s.lowercase(Locale.ROOT), s)
        }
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
