package com.example.audiobook

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.URL

const val PREF_GEMINI_API_KEY = "gemini_api_key"
private const val GEMINI_PRIMARY_MODEL = "gemini-3.8-flash"
private const val GEMINI_FALLBACK_MODEL = "gemini-3.5-flash-lite"

data class LibraryBookPromptItem(
    val id: String,
    val title: String,
    val author: String
)

data class AiBookSeriesAssignment(
    val id: String,
    val seriesName: String?,
    val seriesOrder: Double?
)

data class AiSeriesOrganizationPayload(
    val assignments: List<AiBookSeriesAssignment>,
    val seriesCatalog: Map<String, List<SeriesCatalogEntry>>
)

data class AiSeriesMergeResult(
    val updatedMetaMap: Map<String, CustomBookMeta>,
    val updatedSeriesCatalog: Map<String, List<SeriesCatalogEntry>>,
    val organizedBooksCount: Int,
    val skippedManualCount: Int,
    val seriesCount: Int
)

sealed class GeminiOrganizeResult {
    data class Success(
        val mergeResult: AiSeriesMergeResult,
        val modelUsed: String
    ) : GeminiOrganizeResult()

    data class Failure(val userMessage: String) : GeminiOrganizeResult()
}

/**
 * Parses the strict JSON text returned by Gemini into book assignments and full series catalogs.
 * Tolerates optional markdown code fences and ignores malformed entries safely.
 */
fun parseGeminiSeriesPayload(rawModelText: String): AiSeriesOrganizationPayload? {
    val trimmed = rawModelText.trim()
        .removePrefix("```json")
        .removePrefix("```JSON")
        .removePrefix("```")
        .removeSuffix("```")
        .trim()
    val startIdx = trimmed.indexOf('{')
    val endIdx = trimmed.lastIndexOf('}')
    if (startIdx < 0 || endIdx <= startIdx) return null

    val root = try {
        JSONObject(trimmed.substring(startIdx, endIdx + 1))
    } catch (_: Throwable) {
        return null
    }

    val assignments = mutableListOf<AiBookSeriesAssignment>()
    val booksArr = root.optJSONArray("books") ?: JSONArray()
    for (i in 0 until booksArr.length()) {
        val obj = booksArr.optJSONObject(i) ?: continue
        val id = obj.optString("id", "").trim()
        if (id.isEmpty()) continue
        val rawSeries = if (obj.isNull("seriesName")) "" else obj.optString("seriesName", "").trim()
        val seriesName = rawSeries.takeIf { it.isNotEmpty() && !it.equals("null", ignoreCase = true) }
        val order = if (obj.has("seriesOrder") && !obj.isNull("seriesOrder")) {
            val v = obj.optDouble("seriesOrder", Double.NaN)
            if (!v.isNaN() && !v.isInfinite() && v >= 0.0) v else null
        } else {
            null
        }
        assignments.add(
            AiBookSeriesAssignment(
                id = id,
                seriesName = seriesName,
                seriesOrder = if (seriesName != null) order else null
            )
        )
    }

    val catalog = LinkedHashMap<String, List<SeriesCatalogEntry>>()
    val catalogArr = root.optJSONArray("seriesCatalog") ?: root.optJSONArray("series") ?: JSONArray()
    for (i in 0 until catalogArr.length()) {
        val sObj = catalogArr.optJSONObject(i) ?: continue
        val sName = sObj.optString("seriesName", "").trim()
        val sKey = normalizeSeriesKey(sName)
        if (sKey.isEmpty()) continue
        val itemsArr = sObj.optJSONArray("allBooksInSeries") ?: continue
        val entries = mutableListOf<SeriesCatalogEntry>()
        for (j in 0 until itemsArr.length()) {
            val bObj = itemsArr.optJSONObject(j) ?: continue
            val title = bObj.optString("title", "").trim()
            if (title.isEmpty()) continue
            val author = bObj.optString("author", "").trim()
            val num = if (bObj.has("bookNumber") && !bObj.isNull("bookNumber")) {
                val v = bObj.optDouble("bookNumber", Double.NaN)
                if (!v.isNaN() && !v.isInfinite() && v >= 0.0) v else null
            } else {
                null
            }
            entries.add(SeriesCatalogEntry(bookNumber = num, title = title, author = author))
        }
        if (entries.isNotEmpty()) {
            catalog[sKey] = entries.sortedWith(
                compareBy<SeriesCatalogEntry> { it.bookNumber ?: Double.MAX_VALUE }
                    .thenComparator { a, b -> compareNatural(a.title, b.title) }
            )
        }
    }

    return AiSeriesOrganizationPayload(assignments = assignments, seriesCatalog = catalog)
}

/**
 * Pure non-destructive merger: applies AI series results ONLY to books without a manual user override,
 * and merges discovered series catalogs into the existing seriesCatalog.
 */
fun applyAiSeriesOrganization(
    existingMetaMap: Map<String, CustomBookMeta>,
    existingSeriesCatalog: Map<String, List<SeriesCatalogEntry>>,
    payload: AiSeriesOrganizationPayload
): AiSeriesMergeResult {
    val updatedMeta = LinkedHashMap(existingMetaMap)
    val updatedCatalog = LinkedHashMap(existingSeriesCatalog)

    var organizedCount = 0
    var skippedManual = 0
    val touchedSeries = mutableSetOf<String>()

    for (assignment in payload.assignments) {
        val current = updatedMeta[assignment.id] ?: CustomBookMeta()
        if (current.hasManualSeriesOverride()) {
            skippedManual++
            continue
        }
        val cleanAiSeries = assignment.seriesName?.trim().orEmpty()
        if (cleanAiSeries.isNotEmpty()) {
            val next = normalizeCustomBookMeta(
                current.copy(
                    aiSeries = cleanAiSeries,
                    aiSeriesOrder = assignment.seriesOrder
                )
            )
            updatedMeta[assignment.id] = next
            organizedCount++
            touchedSeries.add(normalizeSeriesKey(cleanAiSeries))
        } else if (current.aiSeries.isNotEmpty() || current.aiSeriesOrder != null) {
            // Clear stale AI guess for a confirmed standalone book while preserving tags
            val next = normalizeCustomBookMeta(current.copy(aiSeries = "", aiSeriesOrder = null))
            if (next.isEmpty()) updatedMeta.remove(assignment.id) else updatedMeta[assignment.id] = next
        }
    }

    for ((seriesKey, entries) in payload.seriesCatalog) {
        val cleanKey = normalizeSeriesKey(seriesKey)
        if (cleanKey.isNotEmpty() && entries.isNotEmpty()) {
            updatedCatalog[cleanKey] = entries
            touchedSeries.add(cleanKey)
        }
    }

    return AiSeriesMergeResult(
        updatedMetaMap = updatedMeta,
        updatedSeriesCatalog = updatedCatalog,
        organizedBooksCount = organizedCount,
        skippedManualCount = skippedManual,
        seriesCount = touchedSeries.size
    )
}

/**
 * Builds the strict JSON prompt containing ONLY book IDs, titles, and authors (never book content).
 */
internal fun buildGeminiSeriesPrompt(items: List<LibraryBookPromptItem>): String {
    val sb = StringBuilder()
    sb.append(
        "You are a librarian organizing a personal Audiobook & eBook library. " +
            "Identify ONLY real published book series (do NOT invent a series for standalone books or group unrelated books by the same author). " +
            "Return STRICT JSON matching this exact schema:\n" +
            "{\n" +
            "  \"books\": [\n" +
            "    { \"id\": \"<exact book id>\", \"seriesName\": \"<series name or null if standalone>\", \"seriesOrder\": <number like 1, 1.5, 2 or null> }\n" +
            "  ],\n" +
            "  \"seriesCatalog\": [\n" +
            "    {\n" +
            "      \"seriesName\": \"<exact seriesName used above>\",\n" +
            "      \"allBooksInSeries\": [\n" +
            "        { \"bookNumber\": 1, \"title\": \"<book title>\", \"author\": \"<author>\" }\n" +
            "      ]\n" +
            "    }\n" +
            "  ]\n" +
            "}\n" +
            "Rules:\n" +
            "- Preserve exact book \"id\" strings.\n" +
            "- For standalone books, set \"seriesName\": null and \"seriesOrder\": null.\n" +
            "- For every identified series, include all main published books in order in \"allBooksInSeries\" so missing titles can be shown.\n" +
            "- Return ONLY valid JSON with no extra commentary.\n\n" +
            "Library items:\n"
    )
    val itemsJson = JSONArray()
    items.forEach { item ->
        itemsJson.put(
            JSONObject()
                .put("id", item.id)
                .put("title", item.title)
                .put("author", item.author)
        )
    }
    sb.append(itemsJson.toString())
    return sb.toString()
}

private data class GeminiHttpCallResult(
    val code: Int,
    val body: String
)

private fun callGeminiGenerateContent(
    modelName: String,
    apiKey: String,
    prompt: String
): GeminiHttpCallResult {
    val endpoint = "https://generativelanguage.googleapis.com/v1beta/models/$modelName:generateContent"
    val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 15_000
        readTimeout = 45_000
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=UTF-8")
        setRequestProperty("x-goog-api-key", apiKey)
    }

    val payloadJson = JSONObject().apply {
        put(
            "contents",
            JSONArray().put(
                JSONObject().put(
                    "parts",
                    JSONArray().put(JSONObject().put("text", prompt))
                )
            )
        )
        put(
            "generationConfig",
            JSONObject()
                .put("responseMimeType", "application/json")
                .put("temperature", 0.1)
        )
    }

    try {
        OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
            writer.write(payloadJson.toString())
            writer.flush()
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = if (stream != null) {
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
        } else {
            ""
        }
        return GeminiHttpCallResult(code = code, body = text)
    } finally {
        conn.disconnect()
    }
}

private fun extractCandidateTextFromGeminiEnvelope(responseBody: String): String? {
    return try {
        val root = JSONObject(responseBody)
        val candidates = root.optJSONArray("candidates") ?: return null
        val first = candidates.optJSONObject(0) ?: return null
        val content = first.optJSONObject("content") ?: return null
        val parts = content.optJSONArray("parts") ?: return null
        val sb = StringBuilder()
        for (i in 0 until parts.length()) {
            val partText = parts.optJSONObject(i)?.optString("text", "").orEmpty()
            if (partText.isNotEmpty()) sb.append(partText)
        }
        sb.toString().ifBlank { null }
    } catch (_: Throwable) {
        null
    }
}

/**
 * Calls Gemini REST API on Dispatchers.IO using the user's locally stored API key.
 * Sends ONLY book IDs, titles, and authors (never book content).
 * Falls back automatically from gemini-3.8-flash to gemini-3.5-flash-lite on HTTP 404.
 */
suspend fun organizeLibrarySeriesWithGemini(
    apiKey: String,
    items: List<LibraryBookPromptItem>,
    existingMetaMap: Map<String, CustomBookMeta>,
    existingSeriesCatalog: Map<String, List<SeriesCatalogEntry>>
): GeminiOrganizeResult = withContext(Dispatchers.IO) {
    val cleanKey = apiKey.trim()
    if (cleanKey.isEmpty()) {
        return@withContext GeminiOrganizeResult.Failure(
            "Add your free Gemini API key in Settings to auto-organize series and detect missing books."
        )
    }
    if (items.isEmpty()) {
        return@withContext GeminiOrganizeResult.Failure(
            "Your library is empty. Add some Audiobooks or eBooks first."
        )
    }

    val prompt = buildGeminiSeriesPrompt(items)
    val modelCandidates = listOf(
        GEMINI_PRIMARY_MODEL,
        GEMINI_FALLBACK_MODEL,
        "gemini-2.5-flash",
        "gemini-2.5-flash-lite"
    )
    try {
        var modelUsed = modelCandidates.first()
        var response = callGeminiGenerateContent(modelUsed, cleanKey, prompt)
        for (idx in 1 until modelCandidates.size) {
            if (response.code != 404) break
            modelUsed = modelCandidates[idx]
            response = callGeminiGenerateContent(modelUsed, cleanKey, prompt)
        }

        when (response.code) {
            in 200..299 -> {
                val modelText = extractCandidateTextFromGeminiEnvelope(response.body)
                    ?: return@withContext GeminiOrganizeResult.Failure(
                        "Gemini returned an empty response. Please try again."
                    )
                val parsed = parseGeminiSeriesPayload(modelText)
                    ?: return@withContext GeminiOrganizeResult.Failure(
                        "Couldn't parse Gemini's series data. Please try again."
                    )
                val merged = applyAiSeriesOrganization(existingMetaMap, existingSeriesCatalog, parsed)
                GeminiOrganizeResult.Success(mergeResult = merged, modelUsed = modelUsed)
            }
            401, 403 -> GeminiOrganizeResult.Failure(
                "Invalid Gemini API key (HTTP ${response.code}). Double-check your key in Settings."
            )
            429 -> GeminiOrganizeResult.Failure(
                "Gemini rate limit reached (HTTP 429). Wait a moment and try again."
            )
            else -> GeminiOrganizeResult.Failure(
                "Gemini request failed (HTTP ${response.code}). Please try again later."
            )
        }
    } catch (_: java.net.UnknownHostException) {
        GeminiOrganizeResult.Failure("No internet connection. Connect to the internet to organize series with AI.")
    } catch (_: java.net.SocketTimeoutException) {
        GeminiOrganizeResult.Failure("Gemini request timed out. Please try again.")
    } catch (_: Throwable) {
        GeminiOrganizeResult.Failure("Couldn't reach Gemini AI. Check your connection and try again.")
    }
}
