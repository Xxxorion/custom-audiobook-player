package com.example.audiobook

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

sealed class RecapGenerationResult {
    data class Success(
        val recapText: String,
        val modelUsed: String
    ) : RecapGenerationResult()

    data class Failure(val userMessage: String) : RecapGenerationResult()
}

/**
 * Isolated interface for AI recap generation so the backend can later be swapped
 * to Firebase AI Logic without modifying any UI screens or ViewModels.
 */
interface RecapAiProvider {
    suspend fun generateSpoilerFreeRecap(
        apiKey: String,
        prompt: String
    ): RecapGenerationResult
}

/**
 * Isolated Gemini REST client for spoiler-free book & series recaps.
 * Uses the user's existing local SharedPreferences "gemini_api_key" via x-goog-api-key header.
 * Primary model: gemini-3.5-flash-lite, falling back to gemini-3.8-flash on HTTP 404.
 */
object GeminiRecapClient : RecapAiProvider {

    const val PRIMARY_MODEL = "gemini-3.5-flash-lite"
    const val FALLBACK_MODEL = "gemini-3.8-flash"

    private val MODEL_FALLBACK_CHAIN = listOf(
        PRIMARY_MODEL,
        FALLBACK_MODEL,
        "gemini-2.5-flash-lite",
        "gemini-2.5-flash"
    )

    private data class HttpResponse(
        val code: Int,
        val body: String
    )

    private fun postGenerateContent(
        modelName: String,
        apiKey: String,
        prompt: String
    ): HttpResponse {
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
                        JSONArray().put(JSONObject().put("text", prompt.take(MAX_RECAP_PROMPT_CHARS)))
                    )
                )
            )
            put(
                "generationConfig",
                JSONObject()
                    .put("temperature", 0.3)
                    .put("maxOutputTokens", 900)
            )
        }

        try {
            OutputStreamWriter(conn.outputStream, Charsets.UTF_8).use { writer ->
                writer.write(payloadJson.toString())
                writer.flush()
            }
            val code = conn.responseCode
            val stream = if (code in 200..299) conn.inputStream else conn.errorStream
            val body = if (stream != null) {
                BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { it.readText() }
            } else {
                ""
            }
            return HttpResponse(code = code, body = body)
        } finally {
            conn.disconnect()
        }
    }

    private fun extractCandidateText(responseBody: String): String? {
        return try {
            val root = JSONObject(responseBody)
            val candidates = root.optJSONArray("candidates") ?: return null
            val first = candidates.optJSONObject(0) ?: return null
            val content = first.optJSONObject("content") ?: return null
            val parts = content.optJSONArray("parts") ?: return null
            val sb = StringBuilder()
            for (i in 0 until parts.length()) {
                val t = parts.optJSONObject(i)?.optString("text", "").orEmpty()
                if (t.isNotEmpty()) sb.append(t)
            }
            sb.toString().trim().ifBlank { null }
        } catch (_: Throwable) {
            null
        }
    }

    override suspend fun generateSpoilerFreeRecap(
        apiKey: String,
        prompt: String
    ): RecapGenerationResult = withContext(Dispatchers.IO) {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) {
            return@withContext RecapGenerationResult.Failure(
                "Add a free Gemini API key in Settings to unlock AI-written spoiler-free recaps."
            )
        }
        val safePrompt = prompt.trim().take(MAX_RECAP_PROMPT_CHARS)
        if (safePrompt.isEmpty()) {
            return@withContext RecapGenerationResult.Failure(
                "Not enough reading progress yet to write a recap."
            )
        }

        try {
            var modelUsed = MODEL_FALLBACK_CHAIN.first()
            var response = postGenerateContent(modelUsed, cleanKey, safePrompt)
            for (i in 1 until MODEL_FALLBACK_CHAIN.size) {
                if (response.code != 404) break
                modelUsed = MODEL_FALLBACK_CHAIN[i]
                response = postGenerateContent(modelUsed, cleanKey, safePrompt)
            }

            when (response.code) {
                in 200..299 -> {
                    val text = extractCandidateText(response.body)
                        ?: return@withContext RecapGenerationResult.Failure(
                            "Gemini returned an empty recap. Please try again."
                        )
                    RecapGenerationResult.Success(recapText = text, modelUsed = modelUsed)
                }
                401, 403 -> RecapGenerationResult.Failure(
                    "Invalid Gemini API key (HTTP ${response.code}). Check your key in Settings."
                )
                429 -> RecapGenerationResult.Failure(
                    "Gemini rate limit reached (HTTP 429). Please wait a moment and try again."
                )
                else -> RecapGenerationResult.Failure(
                    "Couldn't generate recap (HTTP ${response.code}). Please try again later."
                )
            }
        } catch (_: UnknownHostException) {
            RecapGenerationResult.Failure("You're offline. Connect to the internet to generate an AI recap.")
        } catch (_: SocketTimeoutException) {
            RecapGenerationResult.Failure("Gemini request timed out. Please try again.")
        } catch (_: Throwable) {
            RecapGenerationResult.Failure("Couldn't reach Gemini right now. Check your connection and try again.")
        }
    }
}
