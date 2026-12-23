package com.example.data.media

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import com.example.data.model.YouTubeFeedClip
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

const val MAX_RETRY_QUEUE_ENTRIES = 30
const val MAX_AUTO_RETRY_ATTEMPTS = 3

@Serializable
data class RetryQueueEntry(
    val clipId: String,
    val title: String,
    val channelName: String,
    val sourceUrl: String,
    val embedUrl: String? = null,
    val platformName: String = "YouTube",
    val youtubeVideoId: String? = null,
    val thumbnailUrl: String? = null,
    val durationSeconds: Long = 0L,
    val autoSaveToStorage: Boolean = true,
    val autoExtractAudio: Boolean = false,
    val preferAudioOnly: Boolean = false,
    val lastError: String = "Download failed",
    val retryCount: Int = 0,
    val queuedAtMs: Long = System.currentTimeMillis()
) {
    fun toFeedClip(): YouTubeFeedClip = YouTubeFeedClip(
        id = clipId,
        title = title,
        channelName = channelName,
        sourceUrl = sourceUrl,
        directStreamUrl = null,
        embedUrl = embedUrl,
        platformName = platformName,
        youtubeVideoId = youtubeVideoId,
        thumbnailUrl = thumbnailUrl ?: "",
        durationSeconds = durationSeconds,
        isDirectDownloadable = true
    )
}

private val retryQueueJson = Json {
    ignoreUnknownKeys = true
    encodeDefaults = true
}

internal fun encodeRetryQueueEntries(entries: List<RetryQueueEntry>): String =
    retryQueueJson.encodeToString(entries)

internal fun decodeRetryQueueEntries(rawJson: String): List<RetryQueueEntry> {
    if (rawJson.isBlank()) return emptyList()
    return runCatching {
        retryQueueJson.decodeFromString<List<RetryQueueEntry>>(rawJson)
    }.getOrDefault(emptyList())
}

internal fun upsertRetryQueueEntry(
    existing: List<RetryQueueEntry>,
    clip: YouTubeFeedClip,
    autoSaveToStorage: Boolean,
    autoExtractAudio: Boolean,
    preferAudioOnly: Boolean,
    errorMessage: String,
    nowMs: Long = System.currentTimeMillis(),
    maxEntries: Int = MAX_RETRY_QUEUE_ENTRIES
): List<RetryQueueEntry> {
    if (clip.id.startsWith("local_") || clip.id.startsWith("cut_")) return existing
    val prev = existing.firstOrNull { it.clipId == clip.id }
    val nextEntry = RetryQueueEntry(
        clipId = clip.id,
        title = clip.title.ifBlank { prev?.title ?: clip.id },
        channelName = clip.channelName.ifBlank { prev?.channelName ?: "Unknown" },
        sourceUrl = clip.sourceUrl.ifBlank { prev?.sourceUrl.orEmpty() },
        embedUrl = clip.embedUrl ?: prev?.embedUrl,
        platformName = clip.platformName.ifBlank { prev?.platformName ?: "YouTube" },
        youtubeVideoId = clip.youtubeVideoId ?: prev?.youtubeVideoId,
        thumbnailUrl = clip.thumbnailUrl?.ifBlank { null } ?: prev?.thumbnailUrl,
        durationSeconds = if (clip.durationSeconds > 0L) clip.durationSeconds else (prev?.durationSeconds ?: 0L),
        autoSaveToStorage = autoSaveToStorage,
        autoExtractAudio = autoExtractAudio,
        preferAudioOnly = preferAudioOnly,
        lastError = errorMessage.trim().ifBlank { "Download failed" }.take(240),
        retryCount = (prev?.retryCount ?: 0) + 1,
        queuedAtMs = prev?.queuedAtMs ?: nowMs
    )
    return (listOf(nextEntry) + existing.filterNot { it.clipId == clip.id })
        .take(maxEntries.coerceAtLeast(1))
}

internal fun shouldAutoResumeOnNetworkChange(
    previousSignature: String?,
    currentSignature: String?,
    isValidatedInternet: Boolean,
    hasPendingAutoEntries: Boolean,
    autoResumeEnabled: Boolean
): Boolean {
    if (!autoResumeEnabled || !hasPendingAutoEntries || !isValidatedInternet) return false
    if (currentSignature.isNullOrBlank()) return false
    return previousSignature != currentSignature
}

internal fun selectEligibleAutoRetryEntries(
    entries: List<RetryQueueEntry>,
    maxAutoAttempts: Int = MAX_AUTO_RETRY_ATTEMPTS
): List<RetryQueueEntry> = entries.filter { it.retryCount < maxAutoAttempts }

/**
 * Persists failed remote downloads and automatically re-triggers eligible items
 * when device connectivity improves or switches transports (e.g. Wi-Fi <-> Cellular).
 */
class RetryQueueManager(
    context: Context,
    private val onAutoResume: (List<RetryQueueEntry>) -> Unit
) {
    private val appContext = context.applicationContext
    private val queueFile = File(appContext.filesDir, "retry_queue.json")
    private val prefs = appContext.getSharedPreferences("retry_queue_prefs", Context.MODE_PRIVATE)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val lock = Any()

    private val _entries = MutableStateFlow(readFromDisk())
    val entries: StateFlow<List<RetryQueueEntry>> = _entries.asStateFlow()

    private val _autoResumeEnabled = MutableStateFlow(prefs.getBoolean(KEY_AUTO_RESUME, true))
    val autoResumeEnabled: StateFlow<Boolean> = _autoResumeEnabled.asStateFlow()

    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null
    private var lastNetworkSignature: String? = null
    private var resumeDebounceJob: Job? = null

    init {
        registerNetworkMonitor()
    }

    fun setAutoResumeEnabled(enabled: Boolean) {
        _autoResumeEnabled.value = enabled
        prefs.edit().putBoolean(KEY_AUTO_RESUME, enabled).apply()
    }

    fun recordFailure(
        clip: YouTubeFeedClip,
        autoSaveToStorage: Boolean,
        autoExtractAudio: Boolean,
        preferAudioOnly: Boolean,
        errorMessage: String
    ) {
        if (clip.id.startsWith("local_") || clip.id.startsWith("cut_")) return
        val updated = synchronized(lock) {
            val next = upsertRetryQueueEntry(
                existing = _entries.value,
                clip = clip,
                autoSaveToStorage = autoSaveToStorage,
                autoExtractAudio = autoExtractAudio,
                preferAudioOnly = preferAudioOnly,
                errorMessage = errorMessage
            )
            _entries.value = next
            next
        }
        persistAsync(updated)
    }

    fun removeEntry(clipId: String) {
        val updated = synchronized(lock) {
            val next = _entries.value.filterNot { it.clipId == clipId }
            if (next.size == _entries.value.size) return
            _entries.value = next
            next
        }
        persistAsync(updated)
    }

    fun clearAll() {
        val updated = synchronized(lock) {
            if (_entries.value.isEmpty()) return
            _entries.value = emptyList()
            emptyList<RetryQueueEntry>()
        }
        persistAsync(updated)
    }

    fun unregister() {
        resumeDebounceJob?.cancel()
        val cm = connectivityManager
        val cb = networkCallback
        if (cm != null && cb != null) {
            runCatching { cm.unregisterNetworkCallback(cb) }
        }
        networkCallback = null
    }

    private fun registerNetworkMonitor() {
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        connectivityManager = cm
        lastNetworkSignature = readCurrentNetworkSignature(cm)

        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                val transport = transportLabel(caps)
                val signature = "${network.networkHandle}:$transport"
                handleNetworkState(signature, validated)
            }

            override fun onLost(network: Network) {
                val remaining = readCurrentNetworkSignature(cm)
                if (remaining == null) {
                    lastNetworkSignature = null
                }
            }
        }
        networkCallback = callback
        runCatching {
            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            cm.registerNetworkCallback(request, callback)
        }
    }

    private fun handleNetworkState(signature: String, isValidated: Boolean) {
        val eligible = selectEligibleAutoRetryEntries(_entries.value)
        val shouldResume = synchronized(lock) {
            val previous = lastNetworkSignature
            if (isValidated) {
                lastNetworkSignature = signature
            }
            shouldAutoResumeOnNetworkChange(
                previousSignature = previous,
                currentSignature = signature,
                isValidatedInternet = isValidated,
                hasPendingAutoEntries = eligible.isNotEmpty(),
                autoResumeEnabled = _autoResumeEnabled.value
            )
        }
        if (!shouldResume) return

        resumeDebounceJob?.cancel()
        resumeDebounceJob = scope.launch {
            delay(AUTO_RESUME_DEBOUNCE_MS)
            val currentEligible = selectEligibleAutoRetryEntries(_entries.value)
            if (_autoResumeEnabled.value && currentEligible.isNotEmpty()) {
                onAutoResume(currentEligible)
            }
        }
    }

    private fun readCurrentNetworkSignature(cm: ConnectivityManager): String? {
        val active = cm.activeNetwork ?: return null
        val caps = cm.getNetworkCapabilities(active) ?: return null
        val validated = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
        if (!validated) return null
        return "${active.networkHandle}:${transportLabel(caps)}"
    }

    private fun transportLabel(caps: NetworkCapabilities): String = when {
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "WIFI"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "CELLULAR"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ETHERNET"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
        else -> "OTHER"
    }

    private fun readFromDisk(): List<RetryQueueEntry> = runCatching {
        if (!queueFile.exists()) return emptyList()
        decodeRetryQueueEntries(queueFile.readText(Charsets.UTF_8))
    }.getOrDefault(emptyList())

    private fun persistAsync(entries: List<RetryQueueEntry>) {
        scope.launch {
            runCatching {
                queueFile.writeText(encodeRetryQueueEntries(entries), Charsets.UTF_8)
            }
        }
    }

    companion object {
        private const val KEY_AUTO_RESUME = "auto_resume_enabled"
        private const val AUTO_RESUME_DEBOUNCE_MS = 3_000L
    }
}
