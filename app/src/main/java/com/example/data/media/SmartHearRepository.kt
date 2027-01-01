package com.example.data.media

import android.util.Log
import com.google.firebase.Firebase
import com.google.firebase.ai.GenerativeModel
import com.google.firebase.ai.ai
import com.google.firebase.ai.type.QuotaExceededException
import com.google.firebase.ai.type.RequestTimeoutException
import com.google.firebase.ai.type.Schema
import com.google.firebase.ai.type.ServerException
import com.google.firebase.ai.type.ThinkingLevel
import com.google.firebase.ai.type.content
import com.google.firebase.ai.type.generationConfig
import com.google.firebase.ai.type.thinkingConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeout
import org.json.JSONObject

data class SmartHearMatch(
    val title: String,
    val artist: String,
    val searchQuery: String,
    val confidenceLabel: String,
    val reason: String,
    val isPlaceholder: Boolean = false
)

data class SmartHearResult(
    val matches: List<SmartHearMatch>,
    val heardSummary: String,
    val isPlaceholder: Boolean,
    val noticeMessage: String? = null
)

/**
 * Abstraction for Smart Hear audio, voice search, humming, and lyric song identification.
 */
interface SmartHearRepository {
    val isLiveAiConfigured: Boolean

    suspend fun identifyAudio(
        audioBytes: ByteArray,
        mimeType: String,
        hintText: String? = null
    ): Result<SmartHearResult>

    suspend fun identifyFromDescription(
        description: String
    ): Result<SmartHearResult>
}

private const val SMART_HEAR_TAG = "SmartHearAI"
private const val PRIMARY_TIMEOUT_MS = 25_000L
private const val FALLBACK_TIMEOUT_MS = 35_000L

private val TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:429|503|504)\\b")
private val NON_TRANSIENT_HTTP_STATUS_REGEX = Regex("\\b(?:400|401|403)\\b")
private val TRANSIENT_SERVER_ERROR_PHRASES = listOf(
    "unavailable",
    "overloaded",
    "high demand",
    "resource exhausted",
    "resource_exhausted",
    "quota",
    "rate limit",
    "too many requests",
    "deadline exceeded",
)

private val SMART_HEAR_SYSTEM_INSTRUCTION = content {
    text(
        """
        You are Smart Ear, an intelligent music and voice-search assistant inside a YouTube media player.
        Analyze the user's audio clip or text description. The input may be ANY of:
        1. A song playing in the background (vocals, instruments, chorus, melody).
        2. Humming, whistling, or singing a tune.
        3. Spoken voice search (e.g., asking for a song, artist, album, topic, podcast, or video title).
        4. Spoken or typed partial lyrics, rough phrasing, mood, era, or description of a music video.

        Always return up to 4 ranked, realistic YouTube search suggestions.
        - If the user clearly performed a direct voice search (like "Coldplay Yellow" or "acoustic guitar tutorial"), put that exact cleaned query first with confidenceLabel "Voice Search".
        - If music or lyrics match known song(s), return the best candidate song title(s) and artist(s) with concise searchQuery strings formatted for YouTube search (e.g., "Artist - Song Title").
        - Never invent random fake titles; if audio is unclear, say so honestly in heardSummary and suggest the closest plausible query or ask the user to try again closer to the source.
        - Keep heardSummary brief (one short sentence describing what you heard).
        - Use confidenceLabel values like "High", "Medium", "Low", "Voice Search", or "Lyric Match".
        """.trimIndent()
    )
}

private val smartHearSchema = Schema.obj(
    properties = mapOf(
        "heardSummary" to Schema.string(
            description = "Brief one-sentence description of what was heard in the audio or text."
        ),
        "matches" to Schema.array(
            items = Schema.obj(
                properties = mapOf(
                    "title" to Schema.string(description = "Song or video title, or cleaned voice search query."),
                    "artist" to Schema.string(description = "Artist or channel name, or 'YouTube Search' for general voice queries."),
                    "searchQuery" to Schema.string(description = "Best concise query string to search on YouTube."),
                    "confidenceLabel" to Schema.string(description = "Short badge such as High, Medium, Low, Voice Search, or Lyric Match."),
                    "reason" to Schema.string(description = "One short line explaining why this matches.")
                )
            ),
            description = "Up to 4 ranked YouTube search matches."
        )
    )
)

/**
 * Live Gemini-backed Smart Hear repository using Firebase AI Logic with App Check.
 * Uses gemini-4-hydrogen (ThinkingLevel.LOW) with automatic transient failover to
 * gemini-3.5-flash-lite (ThinkingLevel.MINIMAL).
 */
class FirebaseSmartHearRepository : SmartHearRepository {

    override val isLiveAiConfigured: Boolean = true

    private fun smartHearConfig(level: ThinkingLevel) = generationConfig {
        responseMimeType = "application/json"
        responseSchema = smartHearSchema
        maxOutputTokens = 4096
        thinkingConfig = thinkingConfig {
            thinkingLevel = level
        }
    }

    private val primaryModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-4-hydrogen",
            generationConfig = smartHearConfig(ThinkingLevel.LOW),
            systemInstruction = SMART_HEAR_SYSTEM_INSTRUCTION
        )
    }

    private val fallbackModel: GenerativeModel by lazy {
        Firebase.ai.generativeModel(
            modelName = "gemini-3.5-flash-lite",
            generationConfig = smartHearConfig(ThinkingLevel.MINIMAL),
            systemInstruction = SMART_HEAR_SYSTEM_INSTRUCTION
        )
    }

    override suspend fun identifyAudio(
        audioBytes: ByteArray,
        mimeType: String,
        hintText: String?
    ): Result<SmartHearResult> {
        if (audioBytes.isEmpty()) {
            val msg = "No audio was captured. Hold the mic closer and try again."
            AppErrorLogger.recordMessage(
                category = AppErrorCategory.SMART_EAR,
                title = "Smart Ear audio input empty",
                message = msg,
                contextDetails = "Mode: audio | MimeType: $mimeType | Bytes: 0"
            )
            return Result.failure(IllegalArgumentException(msg))
        }
        val cleanedHint = hintText?.trim().orEmpty()
        val prompt = content {
            inlineData(audioBytes, mimeType)
            text(
                buildString {
                    append("Listen to this short audio recording and identify the song, melody, lyrics, or spoken YouTube search query.")
                    if (cleanedHint.isNotBlank()) {
                        append("\nAdditional user hint: ")
                        append(cleanedHint)
                    }
                    append("\nRespond with ranked YouTube search matches matching the JSON schema.")
                }
            )
        }
        val contextSummary = "Mode: audio | MimeType: $mimeType | Bytes: ${audioBytes.size} | HasHint: ${cleanedHint.isNotBlank()}"
        return runStructuredQuery(prompt, contextSummary)
    }

    override suspend fun identifyFromDescription(
        description: String
    ): Result<SmartHearResult> {
        val cleaned = description.trim()
        if (cleaned.isBlank()) {
            val msg = "Enter lyrics or describe the song first."
            AppErrorLogger.recordMessage(
                category = AppErrorCategory.SMART_EAR,
                title = "Smart Ear description empty",
                message = msg,
                contextDetails = "Mode: description | Length: 0"
            )
            return Result.failure(IllegalArgumentException(msg))
        }
        val prompt = content {
            text(
                "Identify likely songs or YouTube videos matching these lyrics, phrase, or description:\n\"$cleaned\"\nRespond with ranked YouTube search matches matching the JSON schema."
            )
        }
        val contextSummary = "Mode: description | Length: ${cleaned.length}"
        return runStructuredQuery(prompt, contextSummary)
    }

    private suspend fun runStructuredQuery(
        prompt: com.google.firebase.ai.type.Content,
        requestContext: String
    ): Result<SmartHearResult> {
        var lastModelName = PRIMARY_MODEL_NAME
        return try {
            val jsonString = runWithFallback(
                onModelAttempt = { modelName -> lastModelName = modelName },
                requestContext = requestContext
            ) { model ->
                val buffer = StringBuilder()
                model.generateContentStream(prompt).collect { chunk ->
                    buffer.append(chunk.text.orEmpty())
                }
                buffer.toString()
            }
            if (jsonString.isBlank()) {
                val msg = "Smart Ear returned an empty response. Please try again."
                AppErrorLogger.recordMessage(
                    category = AppErrorCategory.SMART_EAR,
                    title = "Smart Ear empty AI response",
                    message = msg,
                    contextDetails = "Model: $lastModelName | $requestContext"
                )
                return Result.failure(IllegalStateException(msg))
            }
            val parsed = try {
                parseSmartHearJson(jsonString)
            } catch (parseErr: Exception) {
                AppErrorLogger.recordError(
                    category = AppErrorCategory.SMART_EAR,
                    title = "Smart Ear JSON parse failed",
                    error = parseErr,
                    contextDetails = "Model: $lastModelName | $requestContext | RawSnippet: ${jsonString.take(400)}"
                )
                throw parseErr
            }
            Result.success(parsed)
        } catch (e: TimeoutCancellationException) {
            Log.e(SMART_HEAR_TAG, "Smart Ear timed out after fallback attempt", e)
            AppErrorLogger.recordError(
                category = AppErrorCategory.SMART_EAR,
                title = "Smart Ear request timed out",
                error = e,
                contextDetails = "Model: $lastModelName | PrimaryTimeoutMs: $PRIMARY_TIMEOUT_MS | FallbackTimeoutMs: $FALLBACK_TIMEOUT_MS | $requestContext"
            )
            Result.failure(IllegalStateException("Smart Ear timed out. Check your connection and try again.", e))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(SMART_HEAR_TAG, "Smart Ear Gemini request failed", e)
            val causeChain = buildCauseChain(e)
            AppErrorLogger.recordError(
                category = AppErrorCategory.SMART_EAR,
                title = "Smart Ear AI request failed",
                error = e,
                contextDetails = "Model: $lastModelName | $requestContext | Causes: $causeChain"
            )
            val friendlyMessage = e.localizedMessage?.takeIf { it.isNotBlank() }
                ?: "Could not analyze audio right now. Please try again."
            Result.failure(IllegalStateException(friendlyMessage, e))
        }
    }

    private fun buildCauseChain(error: Throwable): String {
        val parts = mutableListOf<String>()
        var current: Throwable? = error
        var depth = 0
        while (current != null && depth < 4) {
            val detail = current.message?.take(200).orEmpty()
            parts += if (detail.isNotBlank()) {
                "${current::class.java.simpleName}: $detail"
            } else {
                current::class.java.simpleName
            }
            current = current.cause
            depth++
        }
        return parts.joinToString(" -> ")
    }

    private fun parseSmartHearJson(rawJson: String): SmartHearResult {
        val json = JSONObject(rawJson)
        val heardSummary = json.optString("heardSummary").trim()
            .ifBlank { "Here are the closest matches for what you played or said." }
        val matchesArray = json.optJSONArray("matches")
        val matches = buildList {
            if (matchesArray != null) {
                for (i in 0 until matchesArray.length()) {
                    val obj = matchesArray.optJSONObject(i) ?: continue
                    val title = obj.optString("title").trim()
                    val artist = obj.optString("artist").trim().ifBlank { "YouTube Search" }
                    val query = obj.optString("searchQuery").trim().ifBlank {
                        if (artist.equals("YouTube Search", ignoreCase = true)) title else "$artist $title".trim()
                    }
                    if (title.isBlank() && query.isBlank()) continue
                    add(
                        SmartHearMatch(
                            title = title.ifBlank { query },
                            artist = artist,
                            searchQuery = query,
                            confidenceLabel = obj.optString("confidenceLabel").trim().ifBlank { "Match" },
                            reason = obj.optString("reason").trim().ifBlank { "Matched from your audio" },
                            isPlaceholder = false
                        )
                    )
                }
            }
        }
        return SmartHearResult(
            matches = matches,
            heardSummary = heardSummary,
            isPlaceholder = false
        )
    }

    private fun isTransientAiFailure(e: Exception): Boolean {
        if (e is RequestTimeoutException || e is QuotaExceededException) {
            return true
        }
        if (e is ServerException) {
            val message = e.message.orEmpty().lowercase()
            if ("app check" in message || NON_TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message)) {
                return false
            }
            return TRANSIENT_HTTP_STATUS_REGEX.containsMatchIn(message) ||
                TRANSIENT_SERVER_ERROR_PHRASES.any { phrase -> phrase in message }
        }
        return false
    }

    private suspend fun <T> runWithFallback(
        onModelAttempt: (String) -> Unit,
        requestContext: String,
        block: suspend (GenerativeModel) -> T
    ): T {
        try {
            onModelAttempt(PRIMARY_MODEL_NAME)
            return withTimeout(PRIMARY_TIMEOUT_MS) { block(primaryModel) }
        } catch (e: TimeoutCancellationException) {
            currentCoroutineContext().ensureActive()
            Log.w(SMART_HEAR_TAG, "Primary model timed out after ${PRIMARY_TIMEOUT_MS}ms; falling back", e)
            AppErrorLogger.recordError(
                category = AppErrorCategory.SMART_EAR,
                title = "Smart Ear primary model timed out (falling back)",
                error = e,
                contextDetails = "PrimaryModel: $PRIMARY_MODEL_NAME | FallbackModel: $FALLBACK_MODEL_NAME | TimeoutMs: $PRIMARY_TIMEOUT_MS | $requestContext",
                dedupeKey = "smart_ear_primary_timeout"
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            if (!isTransientAiFailure(e)) {
                throw e
            }
            Log.w(SMART_HEAR_TAG, "Primary model hit transient error; falling back", e)
            AppErrorLogger.recordError(
                category = AppErrorCategory.SMART_EAR,
                title = "Smart Ear primary model failover",
                error = e,
                contextDetails = "PrimaryModel: $PRIMARY_MODEL_NAME | FallbackModel: $FALLBACK_MODEL_NAME | $requestContext",
                dedupeKey = "smart_ear_primary_failover"
            )
        }
        onModelAttempt(FALLBACK_MODEL_NAME)
        return withTimeout(FALLBACK_TIMEOUT_MS) { block(fallbackModel) }
    }

    private companion object {
        const val PRIMARY_MODEL_NAME = "gemini-4-hydrogen"
        const val FALLBACK_MODEL_NAME = "gemini-3.5-flash-lite"
    }
}
