package com.example

import com.example.data.local.AudioAnimationMode
import com.example.data.local.ContainerTrackTarget
import com.example.data.local.RestoredContainerReconciler
import com.example.data.local.RestoredContainerRuleStore
import com.example.data.local.RestoredContainerType
import com.example.data.local.UserSettings
import com.example.data.local.buildRuleFromTarget
import com.example.data.local.extractCanonicalYouTubeId
import com.example.data.local.filterSearchSuggestions
import com.example.data.local.mergeRecentSearchQueries
import com.example.data.local.normalizeLooseSongTitleKey
import com.example.data.local.scoreEntityMatchForRule
import com.example.data.media.AppCache
import com.example.data.media.CacheJobState
import com.example.data.media.CacheSpanRecord
import com.example.data.media.CachedClipStatus
import com.example.data.media.ClipCacheJob
import com.example.data.media.SpanReadSlice
import com.example.data.media.Mp3LameEncoder
import com.example.data.media.calculateCacheCoverage
import com.example.data.media.computeSpanReadSlices
import com.example.data.media.isValidLocalMediaFile
import com.example.data.media.validateExportedMediaFile
import com.example.data.model.YouTubeFeedClip
import com.example.data.media.validateMediaHeaderAndSize
import com.example.data.media.computeWriterProgressPercent
import com.example.data.media.countActiveCacheJobs
import com.example.data.media.findFirstAudioTrackIndex
import com.example.data.media.isAacAudioMime
import com.example.data.media.isAudioMediaExtension
import com.example.data.media.pcm16LeSampleToLameInt
import com.example.data.media.pcmFloatToLameInt
import com.example.data.media.resolveInitialStartPositionMs
import com.example.data.media.resolveMediaShareMimeType
import com.example.data.media.resolveStreamMediaExtension
import com.example.data.media.resolveTargetMp3Bitrate
import com.example.data.media.resolveTargetMp3SampleRate
import com.example.data.media.resolveUniqueLocalFile
import com.example.data.media.sanitizeMediaDisplayTitle
import com.example.data.media.sanitizeMediaFileName
import com.example.data.remote.CapturedStreamKind
import com.example.data.remote.YouTubeFeedService
import com.example.data.remote.appendPoTokenIfMissing
import com.example.data.remote.classifyCapturedStreamCandidate
import com.example.data.remote.extractPoTokenFromUrl
import com.example.data.remote.isProgressiveVideoPlaybackUrl
import com.example.data.remote.isStreamUrlUnexpired
import com.example.data.remote.normalizePoToken
import com.example.data.remote.sanitizeCapturedStreamUrl
import com.example.data.media.EqualizerPresets
import com.example.data.media.clampCutRangeMs
import com.example.data.media.computeFadeGain
import com.example.data.media.computeCrossfadeGain
import com.example.data.media.computeWaveformBuckets
import com.example.data.media.formatSavedLocationSummary
import com.example.data.media.normalizeMediaMatchKey
import com.example.data.media.reorderQueueList
import com.example.data.media.resolveUniqueCutFile
import com.example.ui.AppSettingsBackup
import com.example.ui.FolderBackup
import com.example.ui.MediaClipBackup
import com.example.ui.PlaylistBackup
import com.example.ui.components.AudioVisualizerStyle
import com.example.ui.components.VinylTurntableTheme
import com.example.ui.components.computeSeekSwipeTargetMs
import com.example.ui.components.computeSpectrumBarAmplitude
import com.example.ui.components.computeVerticalGestureFraction
import com.example.ui.components.sliceSuggestedClipsPage
import com.example.ui.util.formatBytes
import com.example.ui.util.formatDurationSeconds
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import com.example.data.media.CacheDownloadDiagnosticEntry
import com.example.data.media.CacheDownloadStage
import com.example.data.media.formatAllDiagnosticsReport
import com.example.data.media.formatDiagnosticReport
import com.example.data.media.summarizeStreamUrlForLog
import com.example.data.remote.UmpDemuxer
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.io.path.createTempDirectory

class ExampleUnitTest {

    private val feedService = YouTubeFeedService()

    @Test
    fun extractYouTubeId_handlesStandardShortAndShortsUrls() {
        assertEquals("dQw4w9WgXcQ", feedService.extractYouTubeId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", feedService.extractYouTubeId("https://youtu.be/dQw4w9WgXcQ?t=12"))
        assertEquals("dQw4w9WgXcQ", feedService.extractYouTubeId("https://youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", feedService.extractYouTubeId("dQw4w9WgXcQ"))
        assertNull(feedService.extractYouTubeId("not-a-valid-video"))
    }

    @Test
    fun isDirectMediaUrl_detectsVideoAudioAndHlsUrls() {
        assertTrue(feedService.isDirectMediaUrl("https://example.com/media/clip.mp4"))
        assertTrue(feedService.isDirectMediaUrl("https://example.com/audio/track.mp3?token=abc"))
        assertTrue(feedService.isDirectMediaUrl("https://cdn.example.org/stream/playlist.m3u8"))
        assertTrue(feedService.isDirectMediaUrl("https://example.com/podcast/ep1.m4a"))
        assertFalse(feedService.isDirectMediaUrl("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertFalse(feedService.isDirectMediaUrl("https://vimeo.com/76979871"))
    }

    @Test
    fun looksLikeUrl_and_normalizeUrl_handleMultiplePlatforms() {
        assertTrue(feedService.looksLikeUrl("vimeo.com/76979871"))
        assertTrue(feedService.looksLikeUrl("https://archive.org/details/BigBuckBunny_328"))
        assertFalse(feedService.looksLikeUrl("lofi study music"))
        assertEquals("https://vimeo.com/76979871", feedService.normalizeUrl("vimeo.com/76979871"))
        assertEquals("https://example.com/a.mp3", feedService.normalizeUrl("https://example.com/a.mp3"))
    }

    @Test
    fun formatHelpers_returnExpectedStrings() {
        assertEquals("09:56", formatDurationSeconds(596))
        assertEquals("1:01:05", formatDurationSeconds(3665))
        assertEquals("1.5 MB", formatBytes(1_572_864L))
    }

    @Test
    fun parseDurationText_and_extractYtInitialDataJson_parseSearchMetadata() {
        assertEquals(272L, feedService.parseDurationText("4:32"))
        assertEquals(3735L, feedService.parseDurationText("1:02:15"))
        assertEquals(0L, feedService.parseDurationText("LIVE"))

        val html = """<html><script>var ytInitialData = {"contents":{"nested":{"title":"{braces}"}}};</script></html>"""
        assertEquals(
            """{"contents":{"nested":{"title":"{braces}"}}}""",
            feedService.extractYtInitialDataJson(html)
        )
    }

    @Test
    fun buildSapisidAuthHeader_generatesValidHashWhenCookiePresent() {
        val header = feedService.buildSapisidAuthHeader("PREF=tz=UTC; SAPISID=test_sapisid_value; SID=abc")
        assertTrue(header != null && Regex("^SAPISIDHASH \\d+_[0-9a-f]{40}$").matches(header))
        assertNull(feedService.buildSapisidAuthHeader("PREF=tz=UTC; VISITOR_INFO1_LIVE=xyz"))

        val multiScheme = feedService.buildSapisidAuthHeader(
            cookieHeader = "SAPISID=s1; __Secure-1PAPISID=p1; __Secure-3PAPISID=p3",
            origin = "https://m.youtube.com"
        )
        assertTrue(multiScheme != null)
        assertTrue(multiScheme!!.contains("SAPISIDHASH "))
        assertTrue(multiScheme.contains("SAPISID1PHASH "))
        assertTrue(multiScheme.contains("SAPISID3PHASH "))
    }

    @Test
    fun progressivePlaybackHelpers_validateAndSanitizeCapturedUrls() {
        val prog18 = "https://rr1---sn.googlevideo.com/videoplayback?expire=2000000000&itag=18&sparams=expire%2Citag&sig=abc&range=0-65535&rn=1&rbuf=0"
        assertTrue(isProgressiveVideoPlaybackUrl(prog18))
        val sanitized = sanitizeCapturedStreamUrl(prog18)
        assertEquals(
            "https://rr1---sn.googlevideo.com/videoplayback?expire=2000000000&itag=18&sparams=expire%2Citag&sig=abc",
            sanitized
        )

        // Parameter inside sparams must be retained
        val signedRange = "https://rr1---sn.googlevideo.com/videoplayback?expire=2000000000&itag=22&sparams=expire%2Citag%2Crange&range=0-100&rn=2"
        assertEquals(
            "https://rr1---sn.googlevideo.com/videoplayback?expire=2000000000&itag=22&sparams=expire%2Citag%2Crange&range=0-100",
            sanitizeCapturedStreamUrl(signedRange)
        )

        // DASH video-only itag=137 and HLS/blob URLs must be rejected
        assertFalse(isProgressiveVideoPlaybackUrl("https://rr1---sn.googlevideo.com/videoplayback?itag=137&mime=video/mp4"))
        assertNull(sanitizeCapturedStreamUrl("https://rr1---sn.googlevideo.com/videoplayback?itag=137&mime=video/mp4"))
        assertNull(sanitizeCapturedStreamUrl("blob:https://m.youtube.com/1234-5678"))
        assertNull(sanitizeCapturedStreamUrl("https://manifest.googlevideo.com/api/manifest/hls_playlist/index.m3u8"))

        // Non-YouTube direct MP4 still passes through
        assertEquals("https://cdn.example.org/video.mp4?token=1", sanitizeCapturedStreamUrl("https://cdn.example.org/video.mp4?token=1"))

        // Expiry checks
        assertTrue(isStreamUrlUnexpired(prog18, nowEpochSeconds = 1_999_999_000L))
        assertFalse(isStreamUrlUnexpired(prog18, nowEpochSeconds = 1_999_999_950L))
        assertTrue(isStreamUrlUnexpired("https://cdn.example.org/video.mp4", nowEpochSeconds = 2_000_000_000L))
    }

    @Test
    fun extractYouTubeId_rejectsPlainElevenLetterSearchWords() {
        assertNull(feedService.extractYouTubeId("documentary"))
        assertNull(feedService.extractYouTubeId("programming"))
        assertEquals("abc-123_XYZ", feedService.extractYouTubeId("abc-123_XYZ"))
    }

    @Test
    fun parsePlayerCipherOps_and_applyCipherOps_decipherSyntheticSignature() {
        val fakeJs = """
            var xH={
                aa:function(a){a.reverse()},
                bb:function(a,b){var c=a[0];a[0]=a[b%a.length];a[b%a.length]=c},
                cc:function(a,b){a.splice(0,b)}
            };
            var dSig=function(a){a=a.split("");xH.cc(a,1);xH.aa(a);xH.bb(a,2);return a.join("")};
            c&&d.set("sig",encodeURIComponent(dSig(a)));
        """.trimIndent()
        val ops = feedService.parsePlayerCipherOps(fakeJs)
        assertTrue(ops != null && ops.size == 3)
        // Input: "012345" -> splice(1) => "12345" -> reverse => "54321" -> swap(2) => "34521"
        assertEquals("34521", feedService.applyCipherOps("012345", ops!!))
    }

    @Test
    fun extractBalancedJsonAfter_extractsYtInitialPlayerResponse() {
        val html = """<script>var ytInitialPlayerResponse = {"videoDetails":{"videoId":"dQw4w9WgXcQ","title":"Test {1}"}};</script>"""
        val extracted = feedService.extractBalancedJsonAfter(html, listOf("var ytInitialPlayerResponse = "))
        assertEquals("""{"videoDetails":{"videoId":"dQw4w9WgXcQ","title":"Test {1}"}}""", extracted)
    }

    @Test
    fun cachedClipStatus_and_cacheKeyForClip_reflectCacheCompleteness() {
        assertEquals("clip_abc123", AppCache.cacheKeyForClip("abc123"))

        val empty = CachedClipStatus(null, 0L, -1L, isFullyCached = false, progressPercent = 0)
        assertFalse(empty.isInCache)
        assertFalse(empty.isPartiallyCached)

        val partial = CachedClipStatus("clip_abc123", 512L, 1024L, isFullyCached = false, progressPercent = 50)
        assertTrue(partial.isInCache)
        assertTrue(partial.isPartiallyCached)

        val full = CachedClipStatus("clip_abc123", 1024L, 1024L, isFullyCached = true, progressPercent = 100)
        assertTrue(full.isInCache)
        assertFalse(full.isPartiallyCached)
    }

    @Test
    fun calculateCacheCoverage_handlesContiguousOutOfOrderAndGappedSpans() {
        // Out-of-order (e.g. moov atom cached at end, then body cached from 0) merges to 100%
        val moovAndBody = listOf(
            CacheSpanRecord(900L, 100L, true),
            CacheSpanRecord(0L, 900L, true)
        )
        assertEquals(1000L to true, calculateCacheCoverage(moovAndBody, 1000L, markedFullyBuffered = false))

        // Overlapping spans are merged without overcounting
        val overlapping = listOf(
            CacheSpanRecord(0L, 600L, true),
            CacheSpanRecord(400L, 600L, true)
        )
        assertEquals(1000L to true, calculateCacheCoverage(overlapping, 1000L, markedFullyBuffered = false))

        // Gap in the middle is incomplete
        val gapped = listOf(
            CacheSpanRecord(0L, 400L, true),
            CacheSpanRecord(600L, 400L, true)
        )
        assertEquals(800L to false, calculateCacheCoverage(gapped, 1000L, markedFullyBuffered = true))

        // Unknown content length requires contiguous from zero + markedFullyBuffered
        val unknownFull = listOf(
            CacheSpanRecord(0L, 512L, true),
            CacheSpanRecord(512L, 512L, true)
        )
        assertEquals(1024L to true, calculateCacheCoverage(unknownFull, -1L, markedFullyBuffered = true))
        assertEquals(1024L to false, calculateCacheCoverage(unknownFull, -1L, markedFullyBuffered = false))
    }

    @Test
    fun computeSpanReadSlices_assemblesOverlappingSpansIntoExactBytes() {
        val original = ByteArray(100) { idx -> idx.toByte() }
        val span0Bytes = original.copyOfRange(0, 60)
        val span1Bytes = original.copyOfRange(40, 100)

        val tempDir = createTempDirectory(prefix = "cache_slice_test").toFile()
        try {
            val f0 = File(tempDir, "span0.exo").apply { writeBytes(span0Bytes) }
            val f1 = File(tempDir, "span1.exo").apply { writeBytes(span1Bytes) }

            val records = listOf(
                CacheSpanRecord(40L, 60L, true),
                CacheSpanRecord(0L, 60L, true)
            )
            val files = listOf(f1, f0)
            val slices: List<SpanReadSlice> = computeSpanReadSlices(records, 100L)
            assertEquals(2, slices.size)

            val assembled = ByteArrayOutputStream()
            for (slice in slices) {
                val bytes = files[slice.spanIndex].readBytes()
                assembled.write(bytes, slice.skipBytes.toInt(), slice.readBytes.toInt())
            }
            assertArrayEquals(original, assembled.toByteArray())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun resolveInitialStartPositionMs_resetsToZeroWhenNearOrPastEnd() {
        // Middle of 15s video -> resume where user left off
        assertEquals(6_000L, resolveInitialStartPositionMs(savedPositionMs = 6_000L, durationSeconds = 15L))
        // Near or at end of 15s video -> restart from 0:00 for "watch it again"
        assertEquals(0L, resolveInitialStartPositionMs(savedPositionMs = 13_500L, durationSeconds = 15L))
        assertEquals(0L, resolveInitialStartPositionMs(savedPositionMs = 15_000L, durationSeconds = 15L))
        // Negative / unknown duration -> clamped safely
        assertEquals(0L, resolveInitialStartPositionMs(savedPositionMs = -500L, durationSeconds = 15L))
        assertEquals(4_200L, resolveInitialStartPositionMs(savedPositionMs = 4_200L, durationSeconds = 0L))
    }

    @Test
    fun audioExtractorTrackHelpers_identifyAacAndFirstAudioTrack() {
        assertTrue(isAacAudioMime("audio/mp4a-latm"))
        assertTrue(isAacAudioMime("audio/AAC"))
        assertFalse(isAacAudioMime("audio/opus"))
        assertFalse(isAacAudioMime("video/avc"))
        assertFalse(isAacAudioMime(null))

        assertEquals(1, findFirstAudioTrackIndex(listOf("video/avc", "audio/mp4a-latm")))
        assertEquals(0, findFirstAudioTrackIndex(listOf("audio/mpeg")))
        assertEquals(-1, findFirstAudioTrackIndex(listOf("video/avc", null)))
    }

    @Test
    fun batchCacheJobProgressAndActiveCounters_behaveCorrectly() {
        assertEquals(0, computeWriterProgressPercent(0L, 1000L))
        assertEquals(50, computeWriterProgressPercent(500L, 1000L))
        assertEquals(99, computeWriterProgressPercent(999L, 1000L))
        assertEquals(100, computeWriterProgressPercent(1000L, 1000L))
        assertEquals(50, computeWriterProgressPercent(2048L, -1L))

        val jobs = mapOf(
            "a" to ClipCacheJob("a", "Clip A", CacheJobState.QUEUED),
            "b" to ClipCacheJob("b", "Clip B", CacheJobState.CACHING, progressPercent = 45),
            "c" to ClipCacheJob("c", "Clip C", CacheJobState.EXTRACTING_AUDIO, progressPercent = 80),
            "d" to ClipCacheJob("d", "Clip D", CacheJobState.COMPLETED, progressPercent = 100),
            "e" to ClipCacheJob("e", "Clip E", CacheJobState.FAILED, errorMessage = "Blocked")
        )
        assertEquals(3, countActiveCacheJobs(jobs))
        assertTrue(jobs.getValue("b").isActive)
        assertFalse(jobs.getValue("d").isActive)
        assertFalse(jobs.getValue("e").isActive)
    }

    @Test
    fun mediaExportHelpers_resolveMimeTypesAndSanitizeTitles() {
        assertEquals("video/mp4", resolveMediaShareMimeType("/tmp/offline_video_1.mp4", isAudio = false))
        assertEquals("video/webm", resolveMediaShareMimeType("/tmp/clip.webm", isAudio = false))
        assertEquals("audio/mp4", resolveMediaShareMimeType("/tmp/track.m4a", isAudio = true))
        assertEquals("audio/mpeg", resolveMediaShareMimeType("/tmp/track.mp3", isAudio = true))
        assertEquals("audio/ogg", resolveMediaShareMimeType("/tmp/track.opus", isAudio = true))

        assertEquals("Lo-Fi Study Mix 2026 !", sanitizeMediaDisplayTitle("  Lo-Fi: Study/Mix? <2026>!  ", "Fallback"))
        assertEquals("Fallback", sanitizeMediaDisplayTitle("///:::***", "Fallback"))
    }

    @Test
    fun mp3LameEncoder_encodesValid320KbpsMp3FromStereoPcm16AndFloat() {
        assertEquals(44100, resolveTargetMp3SampleRate(44100))
        assertEquals(48000, resolveTargetMp3SampleRate(48000))
        assertEquals(44100, resolveTargetMp3SampleRate(22050))
        assertEquals(320, resolveTargetMp3Bitrate(320))
        assertEquals(192, resolveTargetMp3Bitrate(192))

        // Verify 16-bit LE and float conversion boundaries
        assertEquals(0, pcm16LeSampleToLameInt(0, 0))
        assertEquals(Int.MAX_VALUE, pcmFloatToLameInt(2.0f))
        assertEquals(Int.MIN_VALUE, pcmFloatToLameInt(-2.0f))

        // Generate 0.5s of 440Hz stereo 16-bit LE PCM at 44.1 kHz
        val sampleRate = 44100
        val frames = sampleRate / 2
        val pcm16 = ByteArray(frames * 4)
        for (i in 0 until frames) {
            val s = (kotlin.math.sin(2.0 * Math.PI * 440.0 * i / sampleRate) * 16000.0).toInt().toShort()
            val lo = (s.toInt() and 0xFF).toByte()
            val hi = ((s.toInt() shr 8) and 0xFF).toByte()
            val idx = i * 4
            pcm16[idx] = lo
            pcm16[idx + 1] = hi
            pcm16[idx + 2] = lo
            pcm16[idx + 3] = hi
        }

        val out = ByteArrayOutputStream()
        Mp3LameEncoder(
            inputSampleRate = sampleRate,
            inputChannels = 2,
            requestedBitrateKbps = 320,
            qualityLevel = Mp3LameEncoder.QUALITY_HIGHEST,
            title = "Test Track ♪",
            artist = "Test Channel"
        ).use { enc ->
            assertEquals(320, enc.bitrateKbps)
            assertEquals(44100, enc.sampleRateOut)
            assertEquals(2, enc.encodedChannels)
            enc.encodePcm16Le(pcm16, pcm16.size, out)
            enc.finish(out)
        }

        val mp3Bytes = out.toByteArray()
        assertTrue("MP3 output should have substantial size", mp3Bytes.size > 15_000)
        // Starts with ID3v2 tag header ("ID3")
        assertEquals('I'.code.toByte(), mp3Bytes[0])
        assertEquals('D'.code.toByte(), mp3Bytes[1])
        assertEquals('3'.code.toByte(), mp3Bytes[2])

        // Find first MPEG-1 Layer III sync frame (0xFF 0xFB) and verify 320 kbps bitrate index (0xE_)
        var found320Frame = false
        for (i in 0 until mp3Bytes.size - 3) {
            val b0 = mp3Bytes[i].toInt() and 0xFF
            val b1 = mp3Bytes[i + 1].toInt() and 0xFF
            val b2 = mp3Bytes[i + 2].toInt() and 0xFF
            if (b0 == 0xFF && (b1 and 0xFE) == 0xFA && ((b2 ushr 4) and 0x0F) == 0x0E) {
                found320Frame = true
                break
            }
        }
        assertTrue("Expected MPEG-1 Layer III 320 kbps frame header", found320Frame)

        // Also test mono 24 kHz float PCM upsampled to 44.1 kHz 320 kbps MP3 without ID3
        val floatFrames = 2400
        val pcmFloat = ByteArray(floatFrames * 4)
        for (i in 0 until floatFrames) {
            val bits = java.lang.Float.floatToIntBits(0.25f * kotlin.math.sin(2.0 * Math.PI * 330.0 * i / 24000.0).toFloat())
            val off = i * 4
            pcmFloat[off] = (bits and 0xFF).toByte()
            pcmFloat[off + 1] = ((bits ushr 8) and 0xFF).toByte()
            pcmFloat[off + 2] = ((bits ushr 16) and 0xFF).toByte()
            pcmFloat[off + 3] = ((bits ushr 24) and 0xFF).toByte()
        }
        val floatOut = ByteArrayOutputStream()
        Mp3LameEncoder(
            inputSampleRate = 24000,
            inputChannels = 1,
            requestedBitrateKbps = 320,
            qualityLevel = Mp3LameEncoder.QUALITY_HIGH
        ).use { enc ->
            assertEquals(44100, enc.sampleRateOut)
            assertEquals(1, enc.encodedChannels)
            enc.encodePcmFloatLe(pcmFloat, pcmFloat.size, floatOut)
            enc.finish(floatOut)
        }
        val floatMp3 = floatOut.toByteArray()
        assertTrue(floatMp3.size > 2000)
        assertEquals(0xFF, floatMp3[0].toInt() and 0xFF)
        assertEquals(0xFA, floatMp3[1].toInt() and 0xFE)
    }

    @Test
    fun sanitizeMediaFileName_preservesCyrillicAndInternationalCharacters() {
        val cyrillic = "Papi Hans - Умирам да живея (Official Video)"
        val sanitized = sanitizeMediaFileName(cyrillic, "fallback_id")
        assertEquals("Papi Hans - Умирам да живея (Official Video)", sanitized)

        val withIllegal = "Papi Hans / Мой: Свят? *<HD>| 2024"
        val sanitizedIllegal = sanitizeMediaFileName(withIllegal, "fallback_id")
        assertEquals("Papi Hans Мой Свят HD 2024", sanitizedIllegal)

        val blankTitle = "   ///:::***   "
        val fallback = sanitizeMediaFileName(blankTitle, "yt_abc123")
        assertEquals("yt_abc123", fallback)
    }

    @Test
    fun resolveUniqueLocalFile_generatesSafeFileNameAndHandlesCollisions() {
        val tempDir = createTempDirectory("naming_test").toFile()
        try {
            val file1 = resolveUniqueLocalFile(tempDir, "Papi Hans - Умирам да живея", "mp4", "yt_12345678901")
            assertEquals("Papi Hans - Умирам да живея.mp4", file1.name)
            file1.writeText("test")

            val file2 = resolveUniqueLocalFile(tempDir, "Papi Hans - Умирам да живея", "mp4", "yt_12345678901")
            assertEquals("Papi Hans - Умирам да живея_8901.mp4", file2.name)
        } finally {
            tempDir.deleteRecursively()
        }
    }


    @Test
    fun paginationMath_calculates10PerPageCorrectly() {
        val pageSize = 10
        val totalItems = 25
        val totalPages = maxOf(1, (totalItems + pageSize - 1) / pageSize)
        assertEquals(3, totalPages)

        val page1 = (0 until totalItems).toList().drop(0).take(pageSize)
        assertEquals(10, page1.size)
        assertEquals(0, page1.first())
        assertEquals(9, page1.last())

        val page3 = (0 until totalItems).toList().drop(20).take(pageSize)
        assertEquals(5, page3.size)
        assertEquals(20, page3.first())
        assertEquals(24, page3.last())
    }

    @Test
    fun parseYouTubeSearchJsonExtended_extractsRenderersAndContinuationToken() {
        val sampleJson = """
            {
              "contents": {
                "twoColumnSearchResultsRenderer": {
                  "primaryContents": {
                    "sectionListRenderer": {
                      "contents": [
                        {
                          "itemSectionRenderer": {
                            "contents": [
                              {
                                "videoRenderer": {
                                  "videoId": "abcdefghijk",
                                  "title": { "runs": [{ "text": "Papi Hans - Кекс" }] },
                                  "ownerText": { "runs": [{ "text": "Papi Hans" }] },
                                  "lengthText": { "simpleText": "3:15" },
                                  "shortViewCountText": { "simpleText": "12M views" }
                                }
                              },
                              {
                                "compactVideoRenderer": {
                                  "videoId": "lmnopqrstuv",
                                  "title": { "simpleText": "Papi Hans - Твой" },
                                  "shortBylineText": { "runs": [{ "text": "Papi Hans Official" }] },
                                  "lengthText": { "simpleText": "2:45" }
                                }
                              }
                            ]
                          }
                        },
                        {
                          "continuationItemRenderer": {
                            "continuationEndpoint": {
                              "continuationCommand": {
                                "token": "NEXT_PAGE_TOKEN_XYZ"
                              }
                            }
                          }
                        }
                      ]
                    }
                  }
                }
              }
            }
        """.trimIndent()

        val result = feedService.parseYouTubeSearchJsonExtended(sampleJson)
        assertEquals(2, result.clips.size)
        assertEquals("Papi Hans - Кекс", result.clips[0].title)
        assertEquals("Papi Hans", result.clips[0].channelName)
        assertEquals(195L, result.clips[0].durationSeconds)
        assertEquals("Papi Hans - Твой", result.clips[1].title)
        assertEquals("Papi Hans Official", result.clips[1].channelName)
        assertEquals("NEXT_PAGE_TOKEN_XYZ", result.continuationToken)
    }

    @Test
    fun externalUrlHelpers_extractUrlsAndResolveVideoOrAudioExtensions() {
        assertEquals(
            "https://vimeo.com/76979871",
            feedService.extractFirstUrl("Check out this clip: https://vimeo.com/76979871!")
        )
        assertEquals(
            "https://streamable.com/abc123",
            feedService.extractFirstUrl("streamable.com/abc123")
        )
        assertTrue(feedService.looksLikeUrl("Check https://cdn.example.org/clip.webm?token=1"))
        assertFalse(feedService.looksLikeUrl("Papi Hans live"))

        assertEquals("webm", resolveStreamMediaExtension("https://cdn.example.org/video.webm?exp=99"))
        assertEquals("mkv", resolveStreamMediaExtension("https://cdn.example.org/movie.mkv"))
        assertEquals("mp3", resolveStreamMediaExtension("https://cdn.example.org/song.mp3?dl=1"))
        assertEquals("m4a", resolveStreamMediaExtension(null, "https://archive.org/download/id/track.m4a"))
        assertTrue(isAudioMediaExtension("mp3"))
        assertTrue(isAudioMediaExtension("ogg"))
        assertFalse(isAudioMediaExtension("webm"))

        assertEquals(
            "https://cdn.example.org/video/sample.webm?token=abc",
            sanitizeCapturedStreamUrl("https://cdn.example.org/video/sample.webm?token=abc")
        )
        assertEquals(
            "https://cdn.example.org/audio/track.ogg",
            sanitizeCapturedStreamUrl("https://cdn.example.org/audio/track.ogg")
        )
        assertNull(sanitizeCapturedStreamUrl("https://cdn.example.org/hls/master.m3u8"))
    }

    @Test
    fun computeSpectrumBarAmplitude_respectsBoundsEnergyAndPhaseVariation() {
        val activeAmps = (0 until 24).map { idx ->
            computeSpectrumBarAmplitude(barIndex = idx, totalBars = 24, phaseRadians = 1.25f, energy = 1f)
        }
        val pausedAmps = (0 until 24).map { idx ->
            computeSpectrumBarAmplitude(barIndex = idx, totalBars = 24, phaseRadians = 1.25f, energy = 0f)
        }
        val shiftedPhaseAmps = (0 until 24).map { idx ->
            computeSpectrumBarAmplitude(barIndex = idx, totalBars = 24, phaseRadians = 3.75f, energy = 1f)
        }

        assertTrue(activeAmps.all { it in 0.08f..1.0f })
        assertTrue(pausedAmps.all { it in 0.08f..0.12f })
        assertTrue(activeAmps.average() > pausedAmps.average())
        assertTrue(activeAmps.distinct().size > 5)
        assertFalse(activeAmps == shiftedPhaseAmps)
    }

    @Test
    fun userSettings_defaultsEnableKeepAwakeBackgroundPlaybackAndAudioAnimation() {
        val defaults = UserSettings()
        assertTrue(defaults.backgroundPlaybackEnabled)
        assertTrue(defaults.keepScreenAwakeDuringPlayback)
        assertTrue(defaults.sleepTimerFadeOut)
        assertEquals("classic_obsidian", defaults.vinylTurntableTheme)
        assertEquals(AudioAnimationMode.ANIMATED, defaults.audioAnimationMode)
        assertEquals(listOf("Animated", "Paused", "Off"), AudioAnimationMode.entries.map { it.label })
    }

    @Test
    fun mergeRecentSearchQueries_dedupesMovesNewestFirstAndCapsSize() {
        val initial = listOf("Papi Hans", "Lo-Fi Beats", "Bulgarian Pop")
        val mergedDup = mergeRecentSearchQueries(initial, "  papi hans  ", maxCount = 12)
        assertEquals(listOf("papi hans", "Lo-Fi Beats", "Bulgarian Pop"), mergedDup)

        val ignoredBlank = mergeRecentSearchQueries(mergedDup, "   ", maxCount = 12)
        assertEquals(mergedDup, ignoredBlank)

        val capped = mergeRecentSearchQueries(listOf("One", "Two", "Three"), "Four", maxCount = 3)
        assertEquals(listOf("Four", "One", "Two"), capped)
    }

    @Test
    fun filterSearchSuggestions_handlesBlankPartialPrefixAndUrls() {
        val recent = listOf("Lofi Hip Hop", "Papi Hans", "Papi Hans Live", "Ambient Piano")

        assertEquals(recent, filterSearchSuggestions(recent, ""))
        assertEquals(
            listOf("Papi Hans", "Papi Hans Live"),
            filterSearchSuggestions(recent, "pap")
        )
        val mixed = listOf("Ambient Mix", "Mix Tape", "Summer Mix")
        assertEquals(
            listOf("Mix Tape", "Ambient Mix", "Summer Mix"),
            filterSearchSuggestions(mixed, "mix")
        )
        assertTrue(filterSearchSuggestions(recent, "https://youtube.com/watch?v=123").isEmpty())
    }

    @Test
    fun audioVisualizerStyle_supportVinylVideoAndLabelResolutions() {
        assertEquals("Vinyl Video", AudioVisualizerStyle.VINYL_VIDEO.label)
        assertEquals("Vinyl Pulse", AudioVisualizerStyle.VINYL_SPECTRUM.label)
        assertEquals("Aurora Waves", AudioVisualizerStyle.AURORA_WAVE.label)

        assertEquals(AudioVisualizerStyle.VINYL_VIDEO, AudioVisualizerStyle.fromLabel("Vinyl Video"))
        assertEquals(AudioVisualizerStyle.VINYL_VIDEO, AudioVisualizerStyle.fromLabel("vinyl video"))
        assertEquals(AudioVisualizerStyle.VINYL_SPECTRUM, AudioVisualizerStyle.fromLabel("Vinyl Pulse"))
        assertEquals(AudioVisualizerStyle.AURORA_WAVE, AudioVisualizerStyle.fromLabel("Aurora Waves"))
        assertEquals(AudioVisualizerStyle.VINYL_VIDEO, AudioVisualizerStyle.fromLabel(null))
        assertEquals(AudioVisualizerStyle.VINYL_VIDEO, AudioVisualizerStyle.fromLabel("unknown"))

        val settings = UserSettings()
        assertEquals("Vinyl Video", settings.audioVisualizerStyle)
    }

    @Test
    fun equalizerPresets_and_vinylTurntableThemes_resolveValidConfigs() {
        val bassBoost = EqualizerPresets.getByName("Bass Boost")
        assertEquals("Bass Boost", bassBoost.name)
        assertEquals(5, bassBoost.bandLevels.size)
        assertTrue(bassBoost.bassBoost > 0)
        assertEquals("Flat", EqualizerPresets.getByName("nonexistent").name)

        assertEquals(VinylTurntableTheme.CLASSIC_OBSIDIAN, VinylTurntableTheme.fromId(null))
        assertEquals(VinylTurntableTheme.CYBERPUNK_NEON, VinylTurntableTheme.fromId("cyberpunk_neon"))
        assertEquals(VinylTurntableTheme.RUBY_CHERRY, VinylTurntableTheme.fromId("RUBY_CHERRY"))
        assertEquals(5, VinylTurntableTheme.entries.size)
    }

    @Test
    fun mp3CutterHelpers_clampRangeComputeFadeAndGenerateUniqueCutFiles() {
        assertEquals(1_000L to 5_000L, clampCutRangeMs(1_000L, 5_000L, 10_000L))
        assertEquals(0L to 500L, clampCutRangeMs(-500L, 200L, 10_000L, minSelectionMs = 500L))
        assertEquals(9_500L to 10_000L, clampCutRangeMs(9_900L, 12_000L, 10_000L, minSelectionMs = 500L))
        assertEquals(0L to 0L, clampCutRangeMs(100L, 200L, 0L))

        // Fade-in & fade-out linear gains
        assertEquals(0.0f, computeFadeGain(1_000L, startMs = 1_000L, endMs = 10_000L, fadeInMs = 2_000L, fadeOutMs = 2_000L), 0.01f)
        assertEquals(0.5f, computeFadeGain(2_000L, startMs = 1_000L, endMs = 10_000L, fadeInMs = 2_000L, fadeOutMs = 2_000L), 0.01f)
        assertEquals(1.0f, computeFadeGain(5_000L, startMs = 1_000L, endMs = 10_000L, fadeInMs = 2_000L, fadeOutMs = 2_000L), 0.01f)
        assertEquals(0.5f, computeFadeGain(9_000L, startMs = 1_000L, endMs = 10_000L, fadeInMs = 2_000L, fadeOutMs = 2_000L), 0.01f)
        assertEquals(0.0f, computeFadeGain(10_000L, startMs = 1_000L, endMs = 10_000L, fadeInMs = 2_000L, fadeOutMs = 2_000L), 0.01f)

        val buckets = computeWaveformBuckets(listOf(0.2f, 0.5f, 1.0f, 0.1f), bucketCount = 2)
        assertEquals(2, buckets.size)
        assertEquals(0.5f, buckets[0], 0.01f)
        assertEquals(1.0f, buckets[1], 0.01f)

        val fallbackBuckets = computeWaveformBuckets(emptyList(), bucketCount = 12)
        assertEquals(12, fallbackBuckets.size)
        assertTrue(fallbackBuckets.all { it in 0.10f..1.0f })

        val dir = createTempDirectory("mp3cut_test").toFile()
        try {
            val f1 = resolveUniqueCutFile(dir, "My Song (Cut)", "mp3")
            assertEquals("My Song (Cut).mp3", f1.name)
            f1.writeText("audio1")

            val f2 = resolveUniqueCutFile(dir, "My Song (Cut)", "mp3")
            assertEquals("My Song (Cut)_2.mp3", f2.name)
            f2.writeText("audio2")

            val f3 = resolveUniqueCutFile(dir, "My Song (Cut)", "mp3")
            assertEquals("My Song (Cut)_3.mp3", f3.name)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun formatSavedLocationSummary_formatsExplicitLabelsAndPaths() {
        assertEquals(
            "Music/OfflineVideoTube/mp3Cut/Track.mp3",
            formatSavedLocationSummary(
                savedLocationLabel = "Music/OfflineVideoTube/mp3Cut/Track.mp3",
                localVideoPath = "/data/user/0/app/files/offline_videos/Track.mp4",
                localAudioPath = "/data/user/0/app/files/offline_audio/mp3Cut/Track.mp3"
            )
        )
        assertEquals(
            "App Storage (offline_videos/Clip.mp4) • App Storage (offline_audio/mp3Cut/Clip.mp3)",
            formatSavedLocationSummary(
                savedLocationLabel = null,
                localVideoPath = "/data/files/offline_videos/Clip.mp4",
                localAudioPath = "/data/files/offline_audio/mp3Cut/Clip.mp3"
            )
        )
        assertNull(formatSavedLocationSummary(null, null, null))
    }

    @Test
    fun sliceSuggestedClipsPage_slicesFiveItemsPerPageCleanly() {
        val clips = (1..12).map { "clip_$it" }
        assertEquals(listOf("clip_1", "clip_2", "clip_3", "clip_4", "clip_5"), sliceSuggestedClipsPage(clips, 1, 5))
        assertEquals(listOf("clip_6", "clip_7", "clip_8", "clip_9", "clip_10"), sliceSuggestedClipsPage(clips, 2, 5))
        assertEquals(listOf("clip_11", "clip_12"), sliceSuggestedClipsPage(clips, 3, 5))
        assertTrue(sliceSuggestedClipsPage(clips, 4, 5).isEmpty())
    }

    @Test
    fun appSettingsBackup_serializesClipsFoldersAndPlaylists() {
        val jsonCodec = kotlinx.serialization.json.Json {
            prettyPrint = true
            ignoreUnknownKeys = true
        }
        val backup = AppSettingsBackup(
            themePreference = "DARK",
            audioQualityKbps = 320,
            autoExtractAudioOnDownload = false,
            audioAnimationMode = "ANIMATED",
            backgroundPlaybackEnabled = true,
            audioVisualizerStyle = "Vinyl Video",
            recentSearches = listOf("chill beats"),
            youtubeCookieHeader = null,
            clips = listOf(
                MediaClipBackup(
                    id = "yt_abc",
                    title = "Track One",
                    channelName = "Artist A",
                    sourceUrl = "https://www.youtube.com/watch?v=abc",
                    youtubeVideoId = "abc"
                )
            ),
            folders = listOf(
                FolderBackup(name = "Favorites", iconKey = "music", mediaIds = listOf("yt_abc"))
            ),
            playlists = listOf(
                PlaylistBackup(name = "Road Trip", folderName = "Favorites", mediaIds = listOf("yt_abc"))
            )
        )
        val encoded = jsonCodec.encodeToString(backup)
        val decoded = jsonCodec.decodeFromString<AppSettingsBackup>(encoded)
        assertEquals(1, decoded.clips.size)
        assertEquals("https://www.youtube.com/watch?v=abc", decoded.clips[0].sourceUrl)
        assertEquals(1, decoded.folders.size)
        assertEquals("Favorites", decoded.folders[0].name)
        assertEquals(1, decoded.playlists.size)
        assertEquals("Road Trip", decoded.playlists[0].name)
        assertEquals("Favorites", decoded.playlists[0].folderName)
        assertEquals(listOf("yt_abc"), decoded.playlists[0].mediaIds)
        assertEquals(0, decoded.crossfadeSeconds)
        assertFalse(decoded.loudnessNormalizationEnabled)
    }

    @Test
    fun computeCrossfadeGain_appliesFadeInFadeOutAndRespectsOffMode() {
        assertEquals(1f, computeCrossfadeGain(1000L, 60_000L, 0, true, 100L, true), 0.001f)
        // Fade-in near track start
        val earlyFadeIn = computeCrossfadeGain(200L, 60_000L, 4, true, 0L, true)
        assertEquals(0.15f, earlyFadeIn, 0.01f)
        // Steady middle playback
        val steady = computeCrossfadeGain(30_000L, 60_000L, 4, true, 10_000L, false)
        assertEquals(1f, steady, 0.001f)
        // Fade-out 2s before end of 4s window -> ~0.525f
        val lateFadeOut = computeCrossfadeGain(58_000L, 60_000L, 4, true, 20_000L, false)
        assertTrue(lateFadeOut in 0.45f..0.60f)
        // No fade-out if no next track
        assertEquals(1f, computeCrossfadeGain(59_000L, 60_000L, 4, false, 20_000L, false), 0.001f)
    }

    @Test
    fun reorderQueueList_movesItemsSafelyAndHandlesOutOfBounds() {
        val items = listOf("A", "B", "C", "D")
        assertEquals(listOf("B", "C", "A", "D"), reorderQueueList(items, 0, 2))
        assertEquals(listOf("A", "D", "B", "C"), reorderQueueList(items, 3, 1))
        assertEquals(items, reorderQueueList(items, -1, 2))
        assertEquals(items, reorderQueueList(items, 1, 9))
        assertEquals(items, reorderQueueList(items, 2, 2))
    }

    @Test
    fun normalizeMediaMatchKey_normalizesTitlesExtensionsAndSuffixes() {
        assertEquals(
            normalizeMediaMatchKey("Papi Hans - Умирам да живея (Official Video)"),
            normalizeMediaMatchKey("Papi Hans - Умирам да живея (Official Video)_a1B2.mp4")
        )
        assertEquals(
            normalizeMediaMatchKey("Lo-Fi Beats: Study Mix"),
            normalizeMediaMatchKey("Lo-Fi Beats Study Mix.mp3")
        )
    }

    @Test
    fun playerGestureMath_computesSeekTargetsAndVerticalFractions() {
        // Horizontal drag halfway right across 90s cap -> +45s
        assertEquals(
            65_000L,
            computeSeekSwipeTargetMs(
                startPositionMs = 20_000L,
                dragDeltaPx = 500f,
                surfaceWidthPx = 1000f,
                durationMs = 180_000L
            )
        )
        // Clamped at 0 and durationMs
        assertEquals(0L, computeSeekSwipeTargetMs(5_000L, -500f, 1000f, 120_000L))
        assertEquals(50_000L, computeSeekSwipeTargetMs(40_000L, 900f, 1000f, 50_000L))

        // Dragging up (negative deltaY) increases brightness/volume fraction
        val raised = computeVerticalGestureFraction(0.5f, dragDeltaY = -200f, surfaceHeightPx = 1000f)
        assertEquals(0.75f, raised, 0.01f)
        val lowered = computeVerticalGestureFraction(0.5f, dragDeltaY = 200f, surfaceHeightPx = 1000f)
        assertEquals(0.25f, lowered, 0.01f)
        assertEquals(1f, computeVerticalGestureFraction(0.9f, -500f, 1000f), 0.001f)
    }

    @Test
    fun appSettingsBackup_preservesCrossfadeAndLoudnessNorm() {
        val jsonCodec = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val backup = AppSettingsBackup(
            themePreference = "SYSTEM",
            audioQualityKbps = 320,
            autoExtractAudioOnDownload = true,
            audioAnimationMode = "ANIMATED",
            backgroundPlaybackEnabled = true,
            audioVisualizerStyle = "Vinyl Video",
            crossfadeSeconds = 4,
            loudnessNormalizationEnabled = true,
            recentSearches = emptyList(),
            youtubeCookieHeader = null
        )
        val encoded = jsonCodec.encodeToString(backup)
        val decoded = jsonCodec.decodeFromString<AppSettingsBackup>(encoded)
        assertEquals(4, decoded.crossfadeSeconds)
        assertTrue(decoded.loudnessNormalizationEnabled)
    }

    @Test
    fun mp3Id3TagHelper_writesReadsAndUpdatesUnicodeTagsWithoutCorruptingAudioFrames() {
        val fakeAudioPayload = byteArrayOf(
            0xFF.toByte(), 0xFB.toByte(), 0xE0.toByte(), 0x00.toByte(),
            0x12, 0x34, 0x56, 0x78
        )
        val tagged = com.example.data.media.Mp3Id3TagHelper.patchMp3BytesWithId3Tags(
            mp3Bytes = fakeAudioPayload,
            title = "Умирам да живея (Live)",
            artist = "Papi Hans",
            album = "Offline Video Tube"
        )
        assertTrue(tagged.size > fakeAudioPayload.size + 128)
        assertEquals('I'.code.toByte(), tagged[0])
        assertEquals('D'.code.toByte(), tagged[1])
        assertEquals('3'.code.toByte(), tagged[2])

        val readFirst = com.example.data.media.Mp3Id3TagHelper.readMp3Id3TagsFromBytes(tagged)
        assertEquals("Умирам да живея (Live)", readFirst.title)
        assertEquals("Papi Hans", readFirst.artist)
        assertEquals("Offline Video Tube", readFirst.album)

        // Verify audio frame bytes remain intact between ID3v2 header and ID3v1 footer
        val v2Size = com.example.data.media.Mp3Id3TagHelper.computeId3v2TotalTagBytes(
            tagged.copyOfRange(0, 10),
            tagged.size.toLong()
        ).toInt()
        val extractedPayload = tagged.copyOfRange(v2Size, tagged.size - 128)
        assertTrue(fakeAudioPayload.contentEquals(extractedPayload))

        // Re-patch with updated Title & Artist and ensure old tag is cleanly replaced
        val updated = com.example.data.media.Mp3Id3TagHelper.patchMp3BytesWithId3Tags(
            mp3Bytes = tagged,
            title = "Кекс (Ringtone Cut)",
            artist = "Папи Ханс",
            album = "My Mix"
        )
        val readUpdated = com.example.data.media.Mp3Id3TagHelper.readMp3Id3TagsFromBytes(updated)
        assertEquals("Кекс (Ringtone Cut)", readUpdated.title)
        assertEquals("Папи Ханс", readUpdated.artist)
        assertEquals("My Mix", readUpdated.album)

        val updatedV2Size = com.example.data.media.Mp3Id3TagHelper.computeId3v2TotalTagBytes(
            updated.copyOfRange(0, 10),
            updated.size.toLong()
        ).toInt()
        assertTrue(fakeAudioPayload.contentEquals(updated.copyOfRange(updatedV2Size, updated.size - 128)))
    }

    @Test
    fun systemToneType_and_mp3CutDestination_exposeRingtoneAndAlarmFolders() {
        assertEquals("Ringtones/OfflineVideoTube", com.example.data.media.SystemToneType.RINGTONE.folderName)
        assertEquals("Alarms/OfflineVideoTube", com.example.data.media.SystemToneType.ALARM.folderName)
        assertTrue(com.example.ui.Mp3CutDestination.entries.contains(com.example.ui.Mp3CutDestination.RINGTONES))
        assertTrue(com.example.ui.Mp3CutDestination.entries.contains(com.example.ui.Mp3CutDestination.ALARMS))
    }

    @Test
    fun sanitizeCapturedStreamUrl_acceptsProxyMirrorStreamsAndRejectsHlsOrVideoOnly() {
        val invidiousLocal = "https://inv.nadeko.net/latest_version?id=dQw4w9WgXcQ&itag=18&local=true"
        assertEquals(invidiousLocal, sanitizeCapturedStreamUrl(invidiousLocal))

        val pipedProxy = "https://pipedproxy.kavin.rocks/videoplayback?id=abc&itag=18&host=rr1.googlevideo.com"
        assertEquals(pipedProxy, sanitizeCapturedStreamUrl(pipedProxy))

        val cobaltTunnel = "https://cobalt-api.kwiatekmiki.com/tunnel?id=xyz&exp=12345&sig=abc"
        assertEquals(cobaltTunnel, sanitizeCapturedStreamUrl(cobaltTunnel))

        assertNull(sanitizeCapturedStreamUrl("https://pipedproxy.kavin.rocks/videoplayback?itag=137&videoonly=true"))
        assertNull(sanitizeCapturedStreamUrl("https://inv.nadeko.net/api/manifest/hls_playlist/index.m3u8"))
    }

    @Test
    fun resolveStreamMediaExtension_identifiesM4aOpusAndMp4AudioFallbacks() {
        assertEquals(
            "m4a",
            com.example.data.media.resolveStreamMediaExtension(
                "https://rr1---sn.googlevideo.com/videoplayback?itag=140&mime=audio%2Fmp4",
                isAudioHint = true
            )
        )
        assertEquals(
            "opus",
            com.example.data.media.resolveStreamMediaExtension(
                "https://rr1---sn.googlevideo.com/videoplayback?itag=251&mime=audio%2Fwebm",
                isAudioHint = true
            )
        )
        assertEquals(
            "m4a",
            com.example.data.media.resolveStreamMediaExtension(
                "https://cobalt-api.example.com/tunnel?id=123",
                isAudioHint = true
            )
        )
    }

    @Test
    fun buildMirrorEmbedUrls_prioritizesCustomMirrorHost() {
        val previous = YouTubeFeedService.customMirrorHost
        try {
            val service = YouTubeFeedService()
            service.setCustomMirrorUrl("https://my-private-mirror.example.com/")
            val urls = YouTubeFeedService.buildMirrorEmbedUrls("dQw4w9WgXcQ")
            assertTrue(urls.isNotEmpty())
            assertTrue(urls.first().startsWith("https://my-private-mirror.example.com/embed/dQw4w9WgXcQ"))
        } finally {
            YouTubeFeedService.customMirrorHost = previous
        }
    }

    @Test
    fun buildMirrorEmbedUrls_promotesWorkingMirrorsAndDemotesFailedMirrors() {
        val previous = YouTubeFeedService.customMirrorHost
        try {
            YouTubeFeedService.customMirrorHost = null
            val sampleVideoId = "dQw4w9WgXcQ"
            val initial = YouTubeFeedService.buildMirrorEmbedUrls(sampleVideoId)
            assertTrue(initial.size >= 3)
            val firstOrigin = YouTubeFeedService.extractOrigin(initial.first())!!
            val targetPromotedOrigin = YouTubeFeedService.extractOrigin(initial.last())!!

            YouTubeFeedService.markMirrorHostFailed(firstOrigin)
            YouTubeFeedService.markMirrorHostSucceeded(targetPromotedOrigin)

            val reordered = YouTubeFeedService.buildMirrorEmbedUrls(sampleVideoId)
            assertTrue(reordered.first().startsWith(targetPromotedOrigin))
            assertTrue(reordered.indexOfFirst { it.startsWith(firstOrigin) } > reordered.indexOfFirst { it.startsWith(targetPromotedOrigin) })
        } finally {
            YouTubeFeedService.customMirrorHost = previous
        }
    }

    @Test
    fun rotateToOtherMirrors_movesTriedMirrorsBehindFreshCandidates() {
        val previous = YouTubeFeedService.customMirrorHost
        try {
            YouTubeFeedService.customMirrorHost = null
            val videoId = "dQw4w9WgXcQ"
            val initial = YouTubeFeedService.buildMirrorEmbedUrls(videoId)
            assertTrue(initial.size >= 4)
            val firstTwo = initial.take(2)
            val firstOrigin = YouTubeFeedService.extractOrigin(firstTwo[0])!!

            YouTubeFeedService.rotateToOtherMirrors(firstTwo)
            val rotated = YouTubeFeedService.buildMirrorEmbedUrls(videoId)
            assertFalse(rotated.first().startsWith(firstOrigin))

            val snapshot = YouTubeFeedService.getMirrorDirectorySnapshot(videoId)
            assertTrue(snapshot.invidiousCount > 0)
            assertTrue(snapshot.pipedCount > 0)
            assertTrue(snapshot.entries.any { it.origin == firstOrigin && it.isRotatedOut })
        } finally {
            YouTubeFeedService.customMirrorHost = previous
        }
    }

    @Test
    fun themePreference_containsVibrantDarkAndLightThemesWithUniqueNames() {
        val entries = com.example.ui.theme.ThemePreference.entries
        assertEquals(18, entries.size)
        assertTrue(entries.all { it.displayName.isNotBlank() })
        assertEquals(entries.size, entries.map { it.displayName }.distinct().size)

        // Preserve original enum names for stored preferences and backup restore
        val legacyNames = listOf("SYSTEM", "DARK", "LIGHT", "CYBERPUNK", "EMERALD", "SUNSET", "MIDNIGHT")
        legacyNames.forEach { name ->
            assertEquals(name, com.example.ui.theme.ThemePreference.valueOf(name).name)
        }

        // Verify both dark and light colorful palettes exist
        assertTrue(entries.count { it.isDark } >= 10)
        assertTrue(entries.count { !it.isDark } >= 5)
    }

    @Test
    fun validateMediaHeaderAndSize_rejectsGlitched27KbAndHtmlResponses() {
        // 0-byte empty file
        assertTrue(validateMediaHeaderAndSize(ByteArray(0), 0L) != null)

        // Valid MP4 ftyp header but glitched 27 KB size (below 64 KB threshold)
        val mp4Header = ByteArray(256).apply {
            this[4] = 'f'.code.toByte()
            this[5] = 't'.code.toByte()
            this[6] = 'y'.code.toByte()
            this[7] = 'p'.code.toByte()
            this[8] = 'i'.code.toByte()
            this[9] = 's'.code.toByte()
            this[10] = 'o'.code.toByte()
            this[11] = 'm'.code.toByte()
        }
        val glitchedSize = 27L * 1024L
        assertTrue(validateMediaHeaderAndSize(mp4Header, glitchedSize, expectedDurationSeconds = 180L, isAudioOnly = false) != null)
        assertTrue(validateMediaHeaderAndSize(mp4Header, glitchedSize, expectedDurationSeconds = 0L, isAudioOnly = false) != null)

        // HTML or JSON error page disguised as a video (even if >= 64 KB)
        val htmlBytes = "<!DOCTYPE html><html><body>403 Forbidden</body></html>".toByteArray()
        assertTrue(validateMediaHeaderAndSize(htmlBytes, 128L * 1024L) != null)
        val jsonBytes = """{"error":"expired stream url"}""".toByteArray()
        assertTrue(validateMediaHeaderAndSize(jsonBytes, 128L * 1024L) != null)

        // Unrecognized garbage header >= 64 KB
        val garbageBytes = ByteArray(64) { 0x21 }
        assertTrue(validateMediaHeaderAndSize(garbageBytes, 128L * 1024L) != null)

        // Valid MP4 >= 64 KB passes
        assertNull(validateMediaHeaderAndSize(mp4Header, 128L * 1024L, expectedDurationSeconds = 180L, isAudioOnly = false))

        // Short valid MP4 test clip (expectedDurationSeconds = 1L) passes when header is valid
        assertNull(validateMediaHeaderAndSize(mp4Header, 27L * 1024L, expectedDurationSeconds = 1L, isAudioOnly = false))

        // Valid WebM EBML header >= 64 KB passes
        val webmHeader = byteArrayOf(0x1A, 0x45, 0xDF.toByte(), 0xA3.toByte(), 0x9F.toByte(), 0x42, 0x86.toByte(), 0x81.toByte(), 0x01, 0x42, 0xF7.toByte(), 0x81.toByte())
        assertNull(validateMediaHeaderAndSize(webmHeader, 96L * 1024L, expectedDurationSeconds = 60L, isAudioOnly = false))

        // Valid MP3 ID3 header >= 8 KB passes, < 8 KB rejected
        val mp3Header = byteArrayOf('I'.code.toByte(), 'D'.code.toByte(), '3'.code.toByte(), 0x04, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00)
        assertNull(validateMediaHeaderAndSize(mp3Header, 16L * 1024L, expectedDurationSeconds = 30L, isAudioOnly = true))
        assertTrue(validateMediaHeaderAndSize(mp3Header, 4L * 1024L, expectedDurationSeconds = 30L, isAudioOnly = true) != null)
    }

    @Test
    fun isValidLocalMediaFile_and_validateExportedMediaFile_validateRealTempFiles() {
        val tempDir = createTempDirectory("media_validation_test").toFile()
        try {
            val truncatedMp4 = File(tempDir, "broken_27kb.mp4").apply {
                val data = ByteArray(27 * 1024)
                data[4] = 'f'.code.toByte()
                data[5] = 't'.code.toByte()
                data[6] = 'y'.code.toByte()
                data[7] = 'p'.code.toByte()
                writeBytes(data)
            }
            assertFalse(isValidLocalMediaFile(truncatedMp4, expectedDurationSeconds = 120L))
            assertTrue(validateExportedMediaFile(truncatedMp4, expectedDurationSeconds = 120L) != null)

            val htmlFakeMp4 = File(tempDir, "fake_html.mp4").apply {
                val html = "<html><body>Access Denied</body></html>".padEnd(80 * 1024, ' ')
                writeText(html)
            }
            assertFalse(isValidLocalMediaFile(htmlFakeMp4, expectedDurationSeconds = 0L))
            assertTrue(validateExportedMediaFile(htmlFakeMp4, expectedDurationSeconds = 0L) != null)

            val healthyMp4 = File(tempDir, "healthy.mp4").apply {
                val data = ByteArray(80 * 1024)
                data[4] = 'f'.code.toByte()
                data[5] = 't'.code.toByte()
                data[6] = 'y'.code.toByte()
                data[7] = 'p'.code.toByte()
                data[8] = 'm'.code.toByte()
                data[9] = 'p'.code.toByte()
                data[10] = '4'.code.toByte()
                data[11] = '2'.code.toByte()
                writeBytes(data)
            }
            assertTrue(isValidLocalMediaFile(healthyMp4, expectedDurationSeconds = 120L))
            assertNull(validateExportedMediaFile(healthyMp4, expectedDurationSeconds = 120L))
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun cacheDiagnostics_countsAndFormatsStatusLinesAccurately() {
        val entries = listOf(
            com.example.data.media.CacheDownloadDiagnosticEntry(
                clipId = "c1",
                title = "Saved Video",
                stage = com.example.data.media.CacheDownloadStage.SUCCESS,
                statusHeadline = "Saved offline & cleaned cache",
                sourceLabel = "InnerTube (ANDROID)",
                cacheOk = false,
                cachedBytes = 12_500_000L,
                downloadOk = true,
                savedLocation = "Movies/OfflineVideoTube/Saved_Video.mp4",
                downloadedBytes = 12_500_000L
            ),
            com.example.data.media.CacheDownloadDiagnosticEntry(
                clipId = "c2",
                title = "Cached Only Clip",
                stage = com.example.data.media.CacheDownloadStage.CACHED_ONLY,
                statusHeadline = "Cached 100%",
                cacheOk = true,
                cachedBytes = 4_200_000L,
                downloadOk = false
            ),
            com.example.data.media.CacheDownloadDiagnosticEntry(
                clipId = "c3",
                title = "Failed Clip",
                stage = com.example.data.media.CacheDownloadStage.FAILED,
                statusHeadline = "Cache / download failed",
                cacheOk = false,
                cachedBytes = 0L,
                downloadOk = false,
                errorMessage = "Only adaptive HLS (.m3u8) streams were returned."
            ),
            com.example.data.media.CacheDownloadDiagnosticEntry(
                clipId = "c4",
                title = "Active Clip",
                stage = com.example.data.media.CacheDownloadStage.IN_PROGRESS,
                statusHeadline = "Downloading stream to cache...",
                cachedBytes = 512_000L
            )
        )

        val counts = com.example.data.media.buildDiagnosticSummaryCounts(entries)
        assertEquals(1, counts.successCount)
        assertEquals(1, counts.cachedOnlyCount)
        assertEquals(1, counts.failedCount)
        assertEquals(1, counts.activeCount)

        assertTrue(com.example.data.media.formatCacheStatusLine(entries[0]).contains("Saved offline & cleaned up"))
        assertTrue(com.example.data.media.formatDownloadStatusLine(entries[0]).contains("Movies/OfflineVideoTube/Saved_Video.mp4"))
        assertTrue(com.example.data.media.formatCacheStatusLine(entries[1]).contains("Complete"))
        assertTrue(com.example.data.media.formatDownloadStatusLine(entries[1]).contains("Cached only"))
        assertTrue(com.example.data.media.formatDownloadStatusLine(entries[2]).contains("Failed"))
        assertEquals("500 KB", com.example.data.media.formatDiagnosticBytes(512_000L))
    }

    @Test
    fun verifyStreamReachable_rejectsHlsWhenDisallowedAndRejectsHtmlErrors() {
        val server = java.net.ServerSocket(0)
        val port = server.localPort
        val worker = kotlin.concurrent.thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                socket.use { sock ->
                    val reader = sock.getInputStream().bufferedReader()
                    val requestLine = reader.readLine().orEmpty()
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.isEmpty()) break
                    }
                    val out = sock.getOutputStream()
                    when {
                        requestLine.contains("/hls") -> {
                            val body = "#EXTM3U\n#EXT-X-VERSION:3\n".toByteArray()
                            val hdr = "HTTP/1.1 200 OK\r\nContent-Type: application/vnd.apple.mpegurl\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                            out.write(hdr.toByteArray())
                            out.write(body)
                        }
                        requestLine.contains("/html") -> {
                            val body = "<!DOCTYPE html><html><body>Forbidden</body></html>".toByteArray()
                            val hdr = "HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                            out.write(hdr.toByteArray())
                            out.write(body)
                        }
                        requestLine.contains("/mp4") -> {
                            val body = byteArrayOf(0, 0, 0, 24, 'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(), 'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte())
                            val hdr = "HTTP/1.1 206 Partial Content\r\nContent-Type: video/mp4\r\nContent-Length: ${body.size}\r\nConnection: close\r\n\r\n"
                            out.write(hdr.toByteArray())
                            out.write(body)
                        }
                        requestLine.contains("/forbidden") -> {
                            out.write("HTTP/1.1 403 Forbidden\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        }
                        else -> {
                            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
                        }
                    }
                    out.flush()
                }
            }
        }

        try {
            val client = okhttp3.OkHttpClient()
            assertFalse(YouTubeFeedService.verifyStreamReachable(client, "http://127.0.0.1:$port/hls?e=1", allowHls = false))
            assertTrue(YouTubeFeedService.verifyStreamReachable(client, "http://127.0.0.1:$port/hls?e=1", allowHls = true))
            assertFalse(YouTubeFeedService.verifyStreamReachable(client, "http://127.0.0.1:$port/html", allowHls = true))
            assertFalse(YouTubeFeedService.verifyStreamReachable(client, "http://127.0.0.1:$port/html", allowHls = false))
            assertTrue(YouTubeFeedService.verifyStreamReachable(client, "http://127.0.0.1:$port/mp4", allowHls = false))
            assertFalse(YouTubeFeedService.verifyStreamReachable(client, "http://127.0.0.1:$port/forbidden", allowHls = false))
            assertFalse(YouTubeFeedService.verifyStreamReachable(client, "http://127.0.0.1:$port/missing", allowHls = false))
        } finally {
            runCatching { server.close() }
            worker.join(1000L)
        }
    }

    @Test
    fun classifyCapturedStreamCandidate_identifiesAdaptiveStreamsStripsRangesAndPreservesPoToken() {
        val adaptiveVid = "https://rr2---sn.googlevideo.com/videoplayback?expire=2000000000&itag=136&mime=video%2Fmp4&sparams=expire%2Citag%2Cmime&sig=s1&n=n1&pot=POT_ABC_123&range=0-131071&rn=4&rbuf=15000&ump=1&srfvp=1"
        val vidCandidate = classifyCapturedStreamCandidate(adaptiveVid)
        assertTrue(vidCandidate != null)
        assertEquals(CapturedStreamKind.ADAPTIVE_MP4_VIDEO, vidCandidate!!.kind)
        assertEquals("136", vidCandidate.itag)
        assertEquals("POT_ABC_123", vidCandidate.poToken)
        assertEquals(
            "https://rr2---sn.googlevideo.com/videoplayback?expire=2000000000&itag=136&mime=video%2Fmp4&sparams=expire%2Citag%2Cmime&sig=s1&n=n1&pot=POT_ABC_123",
            vidCandidate.cleanUrl
        )

        val adaptiveAud = "https://rr2---sn.googlevideo.com/videoplayback?expire=2000000000&itag=140&mime=audio%2Fmp4&sparams=expire%2Citag&sig=s2&range=0-65535&rn=2"
        val audCandidate = classifyCapturedStreamCandidate(adaptiveAud)
        assertTrue(audCandidate != null)
        assertEquals(CapturedStreamKind.ADAPTIVE_MP4_AUDIO, audCandidate!!.kind)
        assertNull(audCandidate.poToken)
        assertEquals(
            "https://rr2---sn.googlevideo.com/videoplayback?expire=2000000000&itag=140&mime=audio%2Fmp4&sparams=expire%2Citag&sig=s2&pot=POT_ABC_123",
            appendPoTokenIfMissing(audCandidate.cleanUrl, vidCandidate.poToken)
        )
        assertEquals("POT_ABC_123", extractPoTokenFromUrl(adaptiveVid))

        // WebM adaptive VP9 + Opus
        val webmVid = classifyCapturedStreamCandidate("https://rr3---sn.googlevideo.com/videoplayback?itag=247&mime=video%2Fwebm&range=0-999")
        assertEquals(CapturedStreamKind.ADAPTIVE_WEBM_VIDEO, webmVid?.kind)
        val webmAud = classifyCapturedStreamCandidate("https://rr3---sn.googlevideo.com/videoplayback?itag=251&mime=audio%2Fwebm&rn=1")
        assertEquals(CapturedStreamKind.ADAPTIVE_WEBM_AUDIO, webmAud?.kind)

        // SABR / OTF / HLS / blob must be rejected
        assertNull(classifyCapturedStreamCandidate("https://rr1---sn.googlevideo.com/videoplayback?itag=136&sabr=1"))
        assertNull(classifyCapturedStreamCandidate("https://rr1---sn.googlevideo.com/videoplayback?itag=136&otf=1"))
        assertNull(classifyCapturedStreamCandidate("https://manifest.googlevideo.com/api/manifest/hls_playlist/index.m3u8"))
        assertNull(classifyCapturedStreamCandidate("blob:https://m.youtube.com/uuid"))
    }

    @Test
    fun umpDemuxer_extractsPrimaryMediaStreamAndSkipsControlPackets() {
        fun encodeVarInt(value: Int): ByteArray {
            return when {
                value < 0x80 -> byteArrayOf(value.toByte())
                value < 0x4000 -> byteArrayOf(
                    ((value and 0x3F) or 0x80).toByte(),
                    (value shr 6).toByte()
                )
                else -> error("Test helper supports < 16384")
            }
        }

        val part1Header = byteArrayOf(0x01, 0x02, 0x03, 0x04)
        val mp4Init = byteArrayOf(
            0x00, 0x00, 0x00, 0x18,
            'f'.code.toByte(), 't'.code.toByte(), 'y'.code.toByte(), 'p'.code.toByte(),
            'i'.code.toByte(), 's'.code.toByte(), 'o'.code.toByte(), 'm'.code.toByte()
        )
        val mp4Chunk2 = byteArrayOf('m'.code.toByte(), 'd'.code.toByte(), 'a'.code.toByte(), 't'.code.toByte())
        val otherTrackChunk = byteArrayOf(0x7F, 0x7E, 0x7D)

        val streamBytes = ByteArrayOutputStream().apply {
            // partType = 20 (MEDIA_HEADER), size = 4
            write(encodeVarInt(20))
            write(encodeVarInt(part1Header.size))
            write(part1Header)

            // partType = 21 (MEDIA), headerId = 0, payload = mp4Init
            write(encodeVarInt(21))
            write(encodeVarInt(1 + mp4Init.size))
            write(0)
            write(mp4Init)

            // partType = 21 (MEDIA), headerId = 1 (secondary track -> must be skipped)
            write(encodeVarInt(21))
            write(encodeVarInt(1 + otherTrackChunk.size))
            write(1)
            write(otherTrackChunk)

            // partType = 21 (MEDIA), headerId = 0, payload = mp4Chunk2 (multi-byte varint test with padding 200)
            val bigChunk = ByteArray(200) { idx -> if (idx < mp4Chunk2.size) mp4Chunk2[idx] else 0x5A }
            write(encodeVarInt(21))
            write(encodeVarInt(1 + bigChunk.size))
            write(0)
            write(bigChunk)
        }.toByteArray()

        assertFalse(UmpDemuxer.looksLikeRawContainer(streamBytes))
        assertTrue(UmpDemuxer.looksLikeRawContainer(mp4Init))

        val out = ByteArrayOutputStream()
        val written = UmpDemuxer.demuxStream(ByteArrayInputStream(streamBytes), out)
        val extracted = out.toByteArray()

        assertEquals((mp4Init.size + 200).toLong(), written)
        assertTrue(UmpDemuxer.looksLikeRawContainer(extracted))
        assertArrayEquals(mp4Init, extracted.copyOfRange(0, mp4Init.size))
        assertArrayEquals(mp4Chunk2, extracted.copyOfRange(mp4Init.size, mp4Init.size + mp4Chunk2.size))
    }

    @Test
    fun diagnosticReports_includeStreamContextTraceAndStackTrace() {
        val urlSummary = summarizeStreamUrlForLog(
            "https://rr2---sn.googlevideo.com/videoplayback?itag=18&mime=video%2Fmp4&pot=TOKEN_99&ump=1&sparams=expire,itag,ump"
        )
        assertTrue(urlSummary.contains("itag=18"))
        assertTrue(urlSummary.contains("pot=yes"))
        assertTrue(urlSummary.contains("ump=1"))
        assertTrue(urlSummary.contains("sparams_has_ump=true"))

        val entry = CacheDownloadDiagnosticEntry(
            clipId = "clip_diag_1",
            title = "Diagnostic Clip",
            stage = CacheDownloadStage.FAILED,
            statusHeadline = "Download failed",
            sourceLabel = "WebPlayer Capture (MP4)",
            errorMessage = "HTTP 403 Forbidden",
            streamDebugSummary = "Video: $urlSummary",
            attemptDetails = "1. WebPlayer Capture HTTP 403\n2. InnerTube failed",
            stackTrace = "java.io.IOException: HTTP 403\n\tat com.example.Test.run(Test.kt:10)",
            timestampMs = 1_760_000_000_000L
        )
        val singleReport = formatDiagnosticReport(entry)
        assertTrue(singleReport.contains("Diagnostic Clip"))
        assertTrue(singleReport.contains("Stream Context:"))
        assertTrue(singleReport.contains("Error: HTTP 403 Forbidden"))
        assertTrue(singleReport.contains("--- Resolution & Network Trace ---"))
        assertTrue(singleReport.contains("--- Stack Trace ---"))

        val fullReport = formatAllDiagnosticsReport(listOf(entry))
        assertTrue(fullReport.contains("Entries: 1"))
        assertTrue(fullReport.contains("1 Failed"))
        assertTrue(fullReport.contains("Entry 1/1"))
        assertTrue(fullReport.contains("java.io.IOException: HTTP 403"))
    }

    @Test
    fun parsePlayerCipherOps_handlesEs6ShorthandArrowAndStringTable() {
        // Variant 1: ES6 arrow function + non-'a' parameter + ES6 shorthand methods
        val es6Js = """
            const z9 = {
                rev(arr) { arr.reverse(); },
                swp(arr, b) { var t = arr[0]; arr[0] = arr[b % arr.length]; arr[b % arr.length] = t; },
                cut(arr, b) { arr.splice(0, b); }
            };
            const dec = (sig) => { sig = sig.split(""); z9.cut(sig, 1); z9.rev(sig); z9.swp(sig, 2); return sig.join(""); };
            c && a.set("sig", encodeURIComponent(dec(decodeURIComponent(m))));
        """.trimIndent()
        val es6Ops = feedService.parsePlayerCipherOps(es6Js)
        assertTrue(es6Ops != null && es6Ops.size == 3)
        assertEquals("34521", feedService.applyCipherOps("012345", es6Ops!!))

        // Variant 2: es6-tcl split string lookup table + bracketed properties
        val tclJs = """
            var L = "split;reverse;splice;join;rev;swp;cut".split(";");
            var hT = {
                [L[4]](p) { p[L[1]](); },
                [L[5]](p, n) { var c = p[0]; p[0] = p[n % p.length]; p[n % p.length] = c; },
                [L[6]](p, n) { p[L[2]](0, n); }
            };
            var dSigTcl = function(tok) {
                tok = tok[L[0]]("");
                hT[L[6]](tok, 1);
                hT[L[4]](tok);
                hT[L[5]](tok, 2);
                return tok[L[3]]("");
            };
            b && c.set("sig", encodeURIComponent(dSigTcl(decodeURIComponent(x))));
        """.trimIndent()
        val tclOps = feedService.parsePlayerCipherOps(tclJs)
        assertTrue(tclOps != null && tclOps.size == 3)
        assertEquals("34521", feedService.applyCipherOps("012345", tclOps!!))
    }

    @Test
    fun jsCipherEngine_instrumentsModernPlayerJsWithSigAndNFunctions() {
        val samplePlayerJs = """
            (function(g) {
                var _sigFn = function(a) { return a.split("").reverse().join(""); };
                var _nArr = [function(a) {
                    try {
                        var x = a.split("");
                        return x.reverse().join("");
                    } catch (err) {
                        return "enhanced_except_sample_" + a;
                    }
                }];
                if (c && d.set("sig", encodeURIComponent(_sigFn(decodeURIComponent(k))))) {}
                if (b = a.get("n")) && (b = _nArr[0](b), a.set("n", b));
            })(_yt_player);
        """.trimIndent()

        val instrumented = com.example.data.remote.JsCipherEngine.instrumentPlayerJs(samplePlayerJs)
        assertEquals("_sigFn", instrumented.sigExpr)
        assertEquals("_nArr[0]", instrumented.nExpr)
        assertTrue(instrumented.jsCode.contains("window.__ytSigFn"))
        assertTrue(instrumented.jsCode.contains("window.__ytNFn"))

        val exportPos = instrumented.jsCode.indexOf("window.__ytSigFn")
        val iifeEndPos = instrumented.jsCode.lastIndexOf("})(_yt_player)")
        assertTrue("Exports must be injected inside _yt_player IIFE", exportPos in 1 until iifeEndPos)

        // Fallback n-finder via enhanced_except_ when .get("n") syntax varies
        val fallbackNJs = """
            (function(g) {
                var _sig2 = function(p) { p = p.split(""); return p.join(""); };
                var _nFallback = function(a) {
                    if (a.length === 0) return "enhanced_except_xyz_" + a;
                    return a;
                };
                encodeURIComponent((0, _sig2)(decodeURIComponent(z)));
            })(_yt_player);
        """.trimIndent()
        val instrumentedFallback = com.example.data.remote.JsCipherEngine.instrumentPlayerJs(fallbackNJs)
        assertEquals("(0,_sig2)", instrumentedFallback.sigExpr)
        assertEquals("_nFallback", instrumentedFallback.nExpr)
    }

    @Test
    fun jsCipherEngine_handlesEs6TclTwoArgCiphersEscapedStringTableAndThisIife() {
        val es6TclJs = """
            (function(g) {
                var W = "quote\"here;;split;sig;n;enhanced_except_t1_".split(";");
                var _notN = function(x) { return x + 1; };
                var _realSig = function(k, a) {
                    a = a[W[2]](W[1]);
                    return a.join("");
                };
                var _realN = function(a) {
                    try {
                        return a.split("").reverse().join("");
                    } catch (e) {
                        return W[5] + a;
                    }
                };
                if (s) {
                    d.set(W[3], encodeURIComponent((0, _realSig)(42, decodeURIComponent(s))));
                }
                if ((b = u.get(W[4]))) {
                    b = _realN(b);
                    u.set(W[4], b);
                }
            })(this._yt_player);
        """.trimIndent()

        val tables = com.example.data.remote.JsCipherEngine.extractStringTables(es6TclJs)
        assertEquals(1, tables.size)
        assertEquals("W", tables[0].varName)
        assertTrue(tables[0].entries.contains("enhanced_except_t1_"))

        val instrumented = com.example.data.remote.JsCipherEngine.instrumentPlayerJs(es6TclJs)
        assertEquals("function(__s){return (0,_realSig)(42,__s);}", instrumented.sigExpr)
        assertEquals("_realN", instrumented.nExpr)

        val exportPos = instrumented.jsCode.indexOf("window.__ytSigFn")
        val iifeEndPos = instrumented.jsCode.lastIndexOf("})(this._yt_player)")
        assertTrue("Exports must be injected inside this._yt_player IIFE", exportPos in 1 until iifeEndPos)
    }

    @Test
    fun parseContentRangeTotalBytes_parsesValidAndUnknownTotals() {
        assertEquals(15_432_100L, com.example.data.media.parseContentRangeTotalBytes("bytes 0-2097151/15432100"))
        assertEquals(-1L, com.example.data.media.parseContentRangeTotalBytes("bytes 0-1023/*"))
        assertEquals(-1L, com.example.data.media.parseContentRangeTotalBytes(null))
    }

    @Test
    fun jsCipherEngine_extractsArrayTablesNestedDecodeParensAndMultiCandidates() {
        val modernEs6TclJs = """
            (function(g) {
                var A = ["url", "split", "sig", "n", "enhanced_except_arr_", "alr"];
                var wd = function(x) { return x; };
                var decoy = wd(decodeURIComponent(foo));
                var realSig = function(k, a) {
                    a = a[A[1]]("");
                    return a.reverse().join("");
                };
                function realNFn(a) {
                    try {
                        return a.split("").reverse().join("");
                    } catch (err) {
                        return A[4] + a;
                    }
                }
                d.set(A[2], encodeURIComponent((0, realSig)(42, decodeURIComponent(c.get("s") || ""))));
                if (b = c.get(String.fromCharCode(110))) {
                    c.set(A[3], realNFn(b));
                }
            })(this._yt_player || {});
        """.trimIndent()

        val tables = com.example.data.remote.JsCipherEngine.extractStringTables(modernEs6TclJs)
        assertEquals(1, tables.size)
        assertEquals("A", tables[0].varName)
        assertEquals("enhanced_except_arr_", tables[0].entries[4])

        val sigCands = com.example.data.remote.JsCipherEngine.findSigCandidates(modernEs6TclJs, tables)
        assertTrue(
            "Expected realSig wrapper to outrank decoy wd: $sigCands",
            sigCands.firstOrNull() == "function(__s){return (0,realSig)(42,__s);}"
        )

        val nCands = com.example.data.remote.JsCipherEngine.findNCandidates(modernEs6TclJs, tables)
        assertTrue("Expected realNFn in nCands: $nCands", nCands.contains("realNFn"))

        val instrumented = com.example.data.remote.JsCipherEngine.instrumentPlayerJs(modernEs6TclJs)
        assertTrue(instrumented.iifeInjected)
        assertTrue(instrumented.sigCandidateCount >= 2)
        assertTrue(instrumented.nCandidateCount >= 1)
        assertTrue(instrumented.jsCode.contains("window.__ytSigExprUsed"))
        assertTrue(instrumented.jsCode.contains("window.__ytNExprUsed"))

        val exportPos = instrumented.jsCode.indexOf("window.__ytSigExprUsed")
        val iifeEndPos = instrumented.jsCode.lastIndexOf("})(this._yt_player || {})")
        assertTrue("Exports must be inside (this._yt_player || {}) IIFE", exportPos in 1 until iifeEndPos)
    }

    @Test
    fun jsCipherEngine_handlesDottedTableXorDispatchersAndBracketCallables() {
        val validXorJs = """
            (function(g) {
                g.d='unused0}split}}reverse}splice}join}length}1970-01-01T09:30:52.000+09:30}1969-12-31T18:16:31.000-05:45'.split("}");
                var jX = {
                    lL: function(a, b) { var c = a[0]; a[0] = a[b % a[g.d[6]]]; a[b % a[g.d[6]]] = c; },
                    Gt: function(a, b) { a[g.d[4]](0, b); },
                    PU: function(a) { a[g.d[3]](); }
                };
                var x = new qG([Lk(decodeURIComponent(a))]);
                Fz = function(a, b, c) {
                    var e = b ^ a;
                    if (a - 7 >= 9 && a - 6 < 25) {
                        let h = c[g.d[e ^ 11]](g.d[e ^ 8]);
                        jX[g.d[e ^ 10]](h, 1);
                        var f = h[g.d[e ^ 15]](g.d[e ^ 8]);
                    }
                    return f;
                };
                TM = function(a, b, c) {
                    var e = b ^ a;
                    if (a << 1 < 31 && a + 9 >= 14) {
                        var t1 = new Date(g.d[e ^ 11]);
                        var t2 = new Date(g.d[e ^ 4]);
                        return c.split("").reverse().join("");
                    }
                };
            })(_yt_player);
        """.trimIndent()
        // Check:
        // Fz xor=10: 10^11=1 ("split"), 10^8=2 (""), 10^15=5 ("join")!
        // TM xor=12: 12^11=7 ("1970-..."), 12^4=8 ("1969-...")!

        val tables = com.example.data.remote.JsCipherEngine.extractStringTables(validXorJs)
        assertTrue("Expected g.d table to be extracted: $tables", tables.any { it.varName == "g.d" })

        val sigCands = com.example.data.remote.JsCipherEngine.findSigCandidates(validXorJs, tables)
        assertFalse("Must never emit malformed [Lk candidate: $sigCands", sigCands.any { it.contains("[Lk") })
        assertTrue("Expected Lk without leading [ in sigCands: $sigCands", sigCands.contains("Lk"))
        assertTrue(
            "Expected Fz XOR probe with xor=10 in sigCands: $sigCands",
            sigCands.any { it.contains("var __fn=Fz,__x=10,") }
        )

        val nCands = com.example.data.remote.JsCipherEngine.findNCandidates(validXorJs, tables)
        assertTrue(
            "Expected TM XOR probe with xor=12 in nCands: $nCands",
            nCands.any { it.contains("var __fn=TM,__x=12,") }
        )

        val instrumented = com.example.data.remote.JsCipherEngine.instrumentPlayerJs(validXorJs)
        assertTrue(instrumented.iifeInjected)
        assertFalse(instrumented.jsCode.contains("return [Lk;"))
        assertTrue(instrumented.jsCode.contains("Fz^10"))
        assertTrue(instrumented.jsCode.contains("TM^12"))
    }

    @Test
    fun jsCipherEngine_prioritizesOuterVmNWrapperOverInnerNewDateHelper() {
        val vmPlayerJs = """
            (function(g) {
                g.d='unused0}split}}join}1970-01-01T09:30:52.000+09:30}1969-12-31T18:16:31.000-05:45}Uag6PIe4_fallback_}'.split("}");
                g.pp=function(a,b,c,e){
                    var f=b^a;
                    var d=new Date(g.d[f^14]);
                    var d2=new Date(g.d[f^15]);
                    return [];
                };
                g.qp=function(a,b,c,e){
                    var f=b^a,h;
                    if(a-2<<1>=a&&(a-9|24)<a)a:{
                        var k=c[g.d[f^11]](g.d[f^8]);
                        var l=[k,null];
                        try{l=g.pp(2,f^10,l)}catch(m){h=g.d[f^12]+c;break a}
                        h=k[g.d[3]](g.d[f^8]);
                    }
                    return h;
                };
            })(_yt_player);
        """.trimIndent()
        // Checkmates:
        // In g.qp: splitIdx=1, emptyIdx=2. 11^1=10, 8^2=10 => xor=10!
        // Inner g.pp: dateIdx 4/5 xor 14/15 => xor=10 (must come AFTER g.qp!).
        val tables = com.example.data.remote.JsCipherEngine.extractStringTables(vmPlayerJs)
        val nCands = com.example.data.remote.JsCipherEngine.findNCandidates(vmPlayerJs, tables)
        assertTrue("Expected g.qp^10 first before inner g.pp: $nCands", nCands.firstOrNull()?.contains("var __fn=g.qp,__x=10,") == true)
    }

    @Test
    fun youTubeFeedService_excludesIosAndAndroidAdaptiveVideoWithoutPoToken() {
        val service = com.example.data.remote.YouTubeFeedService()
        assertTrue(service.shouldExcludeMobileAdaptiveVideoWithoutPot("InnerTube Adaptive (IOS)", "video/mp4; codecs=\"avc1.4d401f\"", hasPoToken = false))
        assertTrue(service.shouldExcludeMobileAdaptiveVideoWithoutPot("InnerTube Adaptive (ANDROID)", "video/webm; codecs=\"vp9\"", hasPoToken = false))
        assertFalse(service.shouldExcludeMobileAdaptiveVideoWithoutPot("InnerTube Adaptive (IOS)", "audio/mp4; codecs=\"mp4a.40.2\"", hasPoToken = false))
        assertFalse(service.shouldExcludeMobileAdaptiveVideoWithoutPot("InnerTube Adaptive (IOS)", "video/mp4; codecs=\"avc1.4d401f\"", hasPoToken = true))
        assertFalse(service.shouldExcludeMobileAdaptiveVideoWithoutPot("InnerTube Adaptive (WEB)", "video/mp4; codecs=\"avc1.4d401f\"", hasPoToken = false))
    }

    @Test
    fun adaptiveScanCipherBreakdown_formatsFailureAndNTransformSummaries() {
        val clean = YouTubeFeedService.AdaptiveScanCipherBreakdown(
            nTransformed = 18,
            nUnchanged = 2,
            nSkipped = 0
        )
        assertEquals(0, clean.totalFailed)
        assertNull(clean.formatFailureSummary())
        assertEquals("nTx=18ok/2unchanged", clean.formatNTransformSummary())

        val detailed = YouTubeFeedService.AdaptiveScanCipherBreakdown(
            noUrlOrCipher = 20,
            missingBaseUrl = 2,
            missingJsPath = 1,
            decipherNull = 3,
            nTransformed = 0,
            nUnchanged = 1,
            nSkipped = 4,
            sampleMissingKeys = "bitrate,itag,mimeType",
            sampleCipherKeys = "s,sp",
            sampleDecipherMeta = "sLen=100, sp=sig, jsAvail=true, ops=0"
        )
        assertEquals(26, detailed.totalFailed)
        val failSummary = detailed.formatFailureSummary()!!
        assertTrue(failSummary.contains("noUrlOrCipher=20[bitrate,itag,mimeType]"))
        assertTrue(failSummary.contains("missingBaseUrl=2[s,sp]"))
        assertTrue(failSummary.contains("missingJsPath=1"))
        assertTrue(failSummary.contains("decipherNull=3[sLen=100, sp=sig, jsAvail=true, ops=0]"))
        assertEquals("nTx=0ok/1unchanged/4skip", detailed.formatNTransformSummary())
    }

    @Test
    fun jsCipherEngine_decodeEvalResultRejectsNullLiteralsInUnitJvm() {
        assertNull(com.example.data.remote.JsCipherEngine.decodeEvalResult(null))
        assertNull(com.example.data.remote.JsCipherEngine.decodeEvalResult("null"))
        assertNull(com.example.data.remote.JsCipherEngine.decodeEvalResult("undefined"))
    }

    @Test
    fun selectDeepProbeOffsets_covers2Mb4MbAnd10MbWithoutExceedingClen() {
        assertEquals(
            listOf(2_200_000L, 4_500_000L, 10_600_000L),
            YouTubeFeedService.selectDeepProbeOffsets("https://rr4---sn.googlevideo.com/videoplayback?itag=136")
        )
        assertEquals(
            listOf(2_200_000L, 4_500_000L, 10_600_000L),
            YouTubeFeedService.selectDeepProbeOffsets("https://rr4---sn.googlevideo.com/videoplayback?itag=136&clen=12000000")
        )
        assertEquals(
            listOf(2_200_000L, 4_500_000L, 8_000_000L - 1024L),
            YouTubeFeedService.selectDeepProbeOffsets("https://rr4---sn.googlevideo.com/videoplayback?itag=136&clen=8000000")
        )
        assertEquals(
            listOf(2_200_000L, 3_500_000L - 1024L),
            YouTubeFeedService.selectDeepProbeOffsets("https://rr4---sn.googlevideo.com/videoplayback?itag=136&clen=3500000")
        )
        assertEquals(
            emptyList<Long>(),
            YouTubeFeedService.selectDeepProbeOffsets("https://rr4---sn.googlevideo.com/videoplayback?itag=136&clen=32000")
        )
    }

    @Test
    fun normalizePoToken_decodesPercentEncodedTokensAndPreservesRoundTrip() {
        val rawDecoded = "MnQ1a+abc/xyz=="
        val urlWithEncodedPot = "https://rr1---sn.googlevideo.com/videoplayback?itag=136&pot=MnQ1a%2Babc%2Fxyz%3D%3D"
        assertEquals(rawDecoded, extractPoTokenFromUrl(urlWithEncodedPot))
        assertEquals(rawDecoded, normalizePoToken("MnQ1a%2Babc%2Fxyz%3D%3D"))

        val appended = appendPoTokenIfMissing(
            "https://rr1---sn.googlevideo.com/videoplayback?itag=136",
            "MnQ1a%2Babc%2Fxyz%3D%3D"
        )
        assertTrue(appended.contains("pot=MnQ1a%2Babc%2Fxyz%3D%3D"))
        assertEquals(rawDecoded, extractPoTokenFromUrl(appended))
    }

    @Test
    fun mediaDaoUpsert_preservesPlaylistAndFolderCrossRefsAcrossDownloadLifecycle() = kotlinx.coroutines.test.runTest {
        // Simulate MediaDao with SQLite ON DELETE CASCADE semantics on delete/replace
        val mediaRows = linkedMapOf<String, com.example.data.model.MediaItemEntity>()
        val playlists = mutableListOf<com.example.data.model.PlaylistEntity>()
        val folders = mutableListOf<com.example.data.model.FolderEntity>()
        val playlistRefs = mutableListOf<com.example.data.model.PlaylistMediaCrossRef>()
        val folderRefs = mutableListOf<com.example.data.model.FolderMediaCrossRef>()
        var nextId = 1L

        val fakeDao = object : com.example.data.local.MediaDao {
            override fun observeAllMedia() = kotlinx.coroutines.flow.flowOf(mediaRows.values.toList())
            override fun observeWatchedClips() = kotlinx.coroutines.flow.flowOf(emptyList<com.example.data.model.MediaItemEntity>())
            override fun observeOfflineVideos() = kotlinx.coroutines.flow.flowOf(emptyList<com.example.data.model.MediaItemEntity>())
            override fun observeOfflineAudio() = kotlinx.coroutines.flow.flowOf(emptyList<com.example.data.model.MediaItemEntity>())
            override fun observeQueueAndBookmarks() = kotlinx.coroutines.flow.flowOf(emptyList<com.example.data.model.MediaItemEntity>())
            override suspend fun getMediaById(id: String) = mediaRows[id]
            override suspend fun getMediaByIds(ids: List<String>) = ids.mapNotNull { mediaRows[it] }
            override suspend fun getAllMediaSnapshot() = mediaRows.values.toList()
            override suspend fun getPendingDownloadItems() = emptyList<com.example.data.model.MediaItemEntity>()
            override suspend fun getBookmarkedNotCompleted() = emptyList<com.example.data.model.MediaItemEntity>()
            override suspend fun insertMediaIfMissingWithRowId(item: com.example.data.model.MediaItemEntity): Long {
                return if (mediaRows.containsKey(item.id)) -1L else {
                    mediaRows[item.id] = item
                    1L
                }
            }
            override suspend fun insertMediaIfMissing(item: com.example.data.model.MediaItemEntity) {
                mediaRows.putIfAbsent(item.id, item)
            }
            override suspend fun updateMedia(item: com.example.data.model.MediaItemEntity) {
                if (mediaRows.containsKey(item.id)) {
                    mediaRows[item.id] = item
                }
            }
            override suspend fun markWatched(id: String, watchedAt: Long) {
                mediaRows[id]?.let { mediaRows[id] = it.copy(watchedAt = watchedAt) }
            }
            override suspend fun updatePlaybackPosition(id: String, positionMs: Long) {}
            override suspend fun setBookmarked(id: String, bookmarked: Boolean) {}
            override suspend fun updateDirectStreamUrl(id: String, streamUrl: String) {}
            override suspend fun updateDownloadQueueState(
                id: String,
                status: com.example.data.model.DownloadStatus,
                downloadType: com.example.data.model.DownloadMediaType,
                scheduledTimeMillis: Long?,
                errorMessage: String?
            ) {}
            override suspend fun updateDownloadProgress(
                id: String,
                status: com.example.data.model.DownloadStatus,
                progress: Int,
                downloadedBytes: Long,
                totalBytes: Long,
                localVideoPath: String?,
                localAudioPath: String?,
                errorMessage: String?
            ) {
                mediaRows[id]?.let {
                    mediaRows[id] = it.copy(
                        downloadStatus = status,
                        downloadProgress = progress,
                        downloadedBytes = downloadedBytes,
                        totalBytes = totalBytes,
                        localVideoPath = localVideoPath,
                        localAudioPath = localAudioPath,
                        errorMessage = errorMessage
                    )
                }
            }
            override suspend fun updateAudioExtraction(
                id: String,
                status: com.example.data.model.ExtractionStatus,
                progress: Int,
                localAudioPath: String?,
                bitrateKbps: Int,
                errorMessage: String?
            ) {}
            override suspend fun updateSavedLocationLabel(id: String, locationLabel: String?) {}
            override suspend fun updateTitleAndArtist(id: String, title: String, artist: String) {}
            override suspend fun deleteMediaById(id: String) {
                mediaRows.remove(id)
                playlistRefs.removeAll { it.mediaId == id }
                folderRefs.removeAll { it.mediaId == id }
            }
            override fun observeFoldersWithContent() = kotlinx.coroutines.flow.flowOf(emptyList<com.example.data.model.FolderWithContent>())
            override suspend fun getAllFoldersSnapshot() = folders.toList()
            override suspend fun insertFolder(folder: com.example.data.model.FolderEntity): Long {
                val id = nextId++
                folders += folder.copy(id = id)
                return id
            }
            override suspend fun updateFolder(folderId: Long, name: String, description: String, iconKey: String) {}
            override suspend fun deleteFolder(folderId: Long) {}
            override suspend fun addMediaToFolder(crossRef: com.example.data.model.FolderMediaCrossRef) {
                if (folderRefs.none { it.folderId == crossRef.folderId && it.mediaId == crossRef.mediaId }) {
                    folderRefs += crossRef
                }
            }
            override suspend fun removeMediaFromFolder(folderId: Long, mediaId: String) {}
            override suspend fun getMaxFolderSortOrder(folderId: Long) = folderRefs.filter { it.folderId == folderId }.maxOfOrNull { it.sortOrder } ?: -1
            override suspend fun getFolderCrossRefs(folderId: Long) = folderRefs.filter { it.folderId == folderId }
            override suspend fun updateFolderItemSortOrder(folderId: Long, mediaId: String, sortOrder: Int) {}
            override fun observeFolderItemsOrdered(folderId: Long) = kotlinx.coroutines.flow.flowOf(emptyList<com.example.data.model.MediaItemEntity>())
            override fun observePlaylistsWithItems() = kotlinx.coroutines.flow.flowOf(emptyList<com.example.data.model.PlaylistWithItems>())
            override suspend fun getAllPlaylistsSnapshot() = playlists.toList()
            override suspend fun insertPlaylist(playlist: com.example.data.model.PlaylistEntity): Long {
                val id = nextId++
                playlists += playlist.copy(id = id)
                return id
            }
            override suspend fun updatePlaylist(playlistId: Long, name: String, description: String, folderId: Long?) {}
            override suspend fun movePlaylistToFolder(playlistId: Long, folderId: Long?) {}
            override suspend fun deletePlaylist(playlistId: Long) {}
            override suspend fun addMediaToPlaylist(crossRef: com.example.data.model.PlaylistMediaCrossRef) {
                if (playlistRefs.none { it.playlistId == crossRef.playlistId && it.mediaId == crossRef.mediaId }) {
                    playlistRefs += crossRef
                }
            }
            override suspend fun removeMediaFromPlaylist(playlistId: Long, mediaId: String) {}
            override suspend fun getMaxPlaylistSortOrder(playlistId: Long) = playlistRefs.filter { it.playlistId == playlistId }.maxOfOrNull { it.sortOrder } ?: -1
            override suspend fun getPlaylistCrossRefs(playlistId: Long) = playlistRefs.filter { it.playlistId == playlistId }
            override suspend fun updatePlaylistItemSortOrder(playlistId: Long, mediaId: String, sortOrder: Int) {}
            override fun observePlaylistItemsOrdered(playlistId: Long) = kotlinx.coroutines.flow.flowOf(emptyList<com.example.data.model.MediaItemEntity>())
        }

        val clipA = com.example.data.model.MediaItemEntity(
            id = "yt_Rr8ljRgcJNM",
            title = "Rammstein - Amerika",
            channelName = "Rammstein Official",
            sourceUrl = "https://www.youtube.com/watch?v=Rr8ljRgcJNM",
            youtubeVideoId = "Rr8ljRgcJNM"
        )
        val clipB = com.example.data.model.MediaItemEntity(
            id = "yt_6iaxDxHUWP8",
            title = "Rammstein - Mein Land",
            channelName = "Rammstein Official",
            sourceUrl = "https://www.youtube.com/watch?v=6iaxDxHUWP8",
            youtubeVideoId = "6iaxDxHUWP8"
        )

        fakeDao.insertMediaIfMissing(clipA)
        fakeDao.insertMediaIfMissing(clipB)
        val p1 = fakeDao.insertPlaylist(com.example.data.model.PlaylistEntity(name = "P1"))
        val p2 = fakeDao.insertPlaylist(com.example.data.model.PlaylistEntity(name = "P2"))
        fakeDao.addMediaToPlaylist(com.example.data.model.PlaylistMediaCrossRef(p1, clipA.id, 0))
        fakeDao.addMediaToPlaylist(com.example.data.model.PlaylistMediaCrossRef(p1, clipB.id, 1))
        fakeDao.addMediaToPlaylist(com.example.data.model.PlaylistMediaCrossRef(p2, clipB.id, 0))

        // Run default Room @Transaction upsertMedia logic (insertIgnore -> -1 -> updateMedia)
        fakeDao.upsertMedia(clipA.copy(watchedAt = 100L))
        fakeDao.upsertMedia(clipB.copy(downloadStatus = com.example.data.model.DownloadStatus.COMPLETED, localVideoPath = "/tmp/b.mp4"))

        assertEquals(setOf(clipA.id, clipB.id), fakeDao.getPlaylistCrossRefs(p1).map { it.mediaId }.toSet())
        assertEquals(setOf(clipB.id), fakeDao.getPlaylistCrossRefs(p2).map { it.mediaId }.toSet())
    }

    @Test
    fun normalizeMediaMatchKey_preservesDistinctUnicodeSongNames() {
        val cyrillicA = normalizeMediaMatchKey("Papi Hans - Умирам да живея (Official Video).mp4")
        val cyrillicB = normalizeMediaMatchKey("Papi Hans - Кеф (Official Video).mp4")
        assertTrue(cyrillicA.isNotBlank())
        assertTrue(cyrillicB.isNotBlank())
        assertTrue(cyrillicA != cyrillicB)
    }

    @Test
    fun restoredContainerMatcher_matchesByYouTubeIdAndLooseSongTitleAndDecodesLegacyBackups() {
        assertEquals(
            "6iaxDxHUWP8",
            extractCanonicalYouTubeId(sourceUrl = "https://youtu.be/6iaxDxHUWP8?si=abc")
        )
        assertEquals(
            "6iaxDxHUWP8",
            extractCanonicalYouTubeId(mediaId = "yt_6iaxDxHUWP8")
        )
        assertEquals(
            normalizeLooseSongTitleKey("Rammstein - Mein Land"),
            normalizeLooseSongTitleKey("Rammstein - Mein Land (Official 4K Video)_a1b2.mp4")
        )

        val legacyJson = """
            {
              "themePreference": "DARK",
              "wifiOnlyDownload": false,
              "chargingOnlyOvernight": false,
              "overnightEnabled": false,
              "overnightHour": 2,
              "overnightMinute": 0,
              "audioQualityKbps": 320,
              "autoExtractAudioOnDownload": true,
              "audioAnimationMode": "ANIMATED",
              "backgroundPlaybackEnabled": true,
              "audioVisualizerStyle": "Vinyl Video",
              "recentSearches": [],
              "youtubeCookieHeader": null,
              "clips": [
                { "id": "local_dead1234", "title": "Rammstein - Mein Land", "sourceUrl": "" }
              ],
              "playlists": [
                { "name": "Rock Mix", "mediaIds": ["local_dead1234", "yt_6iaxDxHUWP8"] },
                { "name": "Gym Mix", "mediaIds": ["local_dead1234"] }
              ]
            }
        """.trimIndent()
        val decoded = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
            .decodeFromString<AppSettingsBackup>(legacyJson)
        assertEquals(1, decoded.clips.size)
        assertEquals("", decoded.clips[0].sourceUrl)
        assertEquals(2, decoded.playlists.size)
        assertEquals(listOf("local_dead1234", "yt_6iaxDxHUWP8"), decoded.playlists[0].mediaIds)
    }

    @Test
    fun restoredContainerReconciler_relinksDownloadedYouTubeClipsToTwoPlaylistsAndReplacesDeadStubs() =
        kotlinx.coroutines.test.runTest {
            val mediaRows = linkedMapOf<String, com.example.data.model.MediaItemEntity>()
            val playlists = mutableListOf<com.example.data.model.PlaylistEntity>()
            val playlistRefs = mutableListOf<com.example.data.model.PlaylistMediaCrossRef>()
            var nextId = 1L

            val fakeDao = object : com.example.data.local.MediaDao {
                override fun observeAllMedia() = kotlinx.coroutines.flow.flowOf(mediaRows.values.toList())
                override fun observeWatchedClips() = kotlinx.coroutines.flow.flowOf(emptyList<com.example.data.model.MediaItemEntity>())
                override fun observeOfflineVideos() = kotlinx.coroutines.flow.flowOf(emptyList<com.example.data.model.MediaItemEntity>())
                override fun observeOfflineAudio() = kotlinx.coroutines.flow.flowOf(emptyList<com.example.data.model.MediaItemEntity>())
                override fun observeQueueAndBookmarks() = kotlinx.coroutines.flow.flowOf(emptyList<com.example.data.model.MediaItemEntity>())
                override suspend fun getMediaById(id: String) = mediaRows[id]
                override suspend fun getMediaByIds(ids: List<String>) = ids.mapNotNull { mediaRows[it] }
                override suspend fun getAllMediaSnapshot() = mediaRows.values.toList()
                override suspend fun getPendingDownloadItems() = emptyList<com.example.data.model.MediaItemEntity>()
                override suspend fun getBookmarkedNotCompleted() = emptyList<com.example.data.model.MediaItemEntity>()
                override suspend fun insertMediaIfMissingWithRowId(item: com.example.data.model.MediaItemEntity): Long =
                    if (mediaRows.containsKey(item.id)) -1L else {
                        mediaRows[item.id] = item
                        1L
                    }
                override suspend fun insertMediaIfMissing(item: com.example.data.model.MediaItemEntity) {
                    mediaRows.putIfAbsent(item.id, item)
                }
                override suspend fun updateMedia(item: com.example.data.model.MediaItemEntity) {
                    if (mediaRows.containsKey(item.id)) mediaRows[item.id] = item
                }
                override suspend fun markWatched(id: String, watchedAt: Long) {}
                override suspend fun updatePlaybackPosition(id: String, positionMs: Long) {}
                override suspend fun setBookmarked(id: String, bookmarked: Boolean) {}
                override suspend fun updateDirectStreamUrl(id: String, streamUrl: String) {}
                override suspend fun updateDownloadQueueState(
                    id: String,
                    status: com.example.data.model.DownloadStatus,
                    downloadType: com.example.data.model.DownloadMediaType,
                    scheduledTimeMillis: Long?,
                    errorMessage: String?
                ) {}
                override suspend fun updateDownloadProgress(
                    id: String,
                    status: com.example.data.model.DownloadStatus,
                    progress: Int,
                    downloadedBytes: Long,
                    totalBytes: Long,
                    localVideoPath: String?,
                    localAudioPath: String?,
                    errorMessage: String?
                ) {}
                override suspend fun updateAudioExtraction(
                    id: String,
                    status: com.example.data.model.ExtractionStatus,
                    progress: Int,
                    localAudioPath: String?,
                    bitrateKbps: Int,
                    errorMessage: String?
                ) {}
                override suspend fun updateSavedLocationLabel(id: String, locationLabel: String?) {}
                override suspend fun updateTitleAndArtist(id: String, title: String, artist: String) {}
                override suspend fun deleteMediaById(id: String) {
                    mediaRows.remove(id)
                    playlistRefs.removeAll { it.mediaId == id }
                }
                override fun observeFoldersWithContent() = kotlinx.coroutines.flow.flowOf(emptyList<com.example.data.model.FolderWithContent>())
                override suspend fun getAllFoldersSnapshot() = emptyList<com.example.data.model.FolderEntity>()
                override suspend fun insertFolder(folder: com.example.data.model.FolderEntity) = 1L
                override suspend fun updateFolder(folderId: Long, name: String, description: String, iconKey: String) {}
                override suspend fun deleteFolder(folderId: Long) {}
                override suspend fun addMediaToFolder(crossRef: com.example.data.model.FolderMediaCrossRef) {}
                override suspend fun removeMediaFromFolder(folderId: Long, mediaId: String) {}
                override suspend fun getMaxFolderSortOrder(folderId: Long) = -1
                override suspend fun getFolderCrossRefs(folderId: Long) = emptyList<com.example.data.model.FolderMediaCrossRef>()
                override suspend fun updateFolderItemSortOrder(folderId: Long, mediaId: String, sortOrder: Int) {}
                override fun observeFolderItemsOrdered(folderId: Long) = kotlinx.coroutines.flow.flowOf(emptyList<com.example.data.model.MediaItemEntity>())
                override fun observePlaylistsWithItems() = kotlinx.coroutines.flow.flowOf(emptyList<com.example.data.model.PlaylistWithItems>())
                override suspend fun getAllPlaylistsSnapshot() = playlists.toList()
                override suspend fun insertPlaylist(playlist: com.example.data.model.PlaylistEntity): Long {
                    val id = nextId++
                    playlists += playlist.copy(id = id)
                    return id
                }
                override suspend fun updatePlaylist(playlistId: Long, name: String, description: String, folderId: Long?) {}
                override suspend fun movePlaylistToFolder(playlistId: Long, folderId: Long?) {}
                override suspend fun deletePlaylist(playlistId: Long) {}
                override suspend fun addMediaToPlaylist(crossRef: com.example.data.model.PlaylistMediaCrossRef) {
                    if (playlistRefs.none { it.playlistId == crossRef.playlistId && it.mediaId == crossRef.mediaId }) {
                        playlistRefs += crossRef
                    }
                }
                override suspend fun removeMediaFromPlaylist(playlistId: Long, mediaId: String) {
                    playlistRefs.removeAll { it.playlistId == playlistId && it.mediaId == mediaId }
                }
                override suspend fun getMaxPlaylistSortOrder(playlistId: Long) =
                    playlistRefs.filter { it.playlistId == playlistId }.maxOfOrNull { it.sortOrder } ?: -1
                override suspend fun getPlaylistCrossRefs(playlistId: Long) =
                    playlistRefs.filter { it.playlistId == playlistId }.sortedBy { it.sortOrder }
                override suspend fun updatePlaylistItemSortOrder(playlistId: Long, mediaId: String, sortOrder: Int) {
                    playlistRefs.replaceAll { ref ->
                        if (ref.playlistId == playlistId && ref.mediaId == mediaId) ref.copy(sortOrder = sortOrder) else ref
                    }
                }
                override fun observePlaylistItemsOrdered(playlistId: Long) = kotlinx.coroutines.flow.flowOf(emptyList<com.example.data.model.MediaItemEntity>())
            }

            val ruleStore = RestoredContainerRuleStore.inMemory()
            val reconciler = RestoredContainerReconciler(fakeDao, ruleStore)

            val p1 = fakeDao.insertPlaylist(com.example.data.model.PlaylistEntity(name = "Rock Favorites"))
            val p2 = fakeDao.insertPlaylist(com.example.data.model.PlaylistEntity(name = "Driving Mix"))

            // Stub from backup that had a local_* ID before wipe (no file on disk)
            val deadStub = com.example.data.model.MediaItemEntity(
                id = "local_old999",
                title = "Rammstein - Mein Land",
                channelName = "Rammstein Official",
                sourceUrl = ""
            )
            fakeDao.insertMediaIfMissing(deadStub)

            val meinLandTarget = ContainerTrackTarget(
                mediaId = "local_old999",
                title = "Rammstein - Mein Land",
                channelName = "Rammstein Official",
                sourceUrl = ""
            )
            val laichzeitTarget = ContainerTrackTarget(
                mediaId = "yt_yh6lt1QgPQQ",
                title = "Laichzeit",
                channelName = "Rammstein Official",
                sourceUrl = "https://www.youtube.com/watch?v=yh6lt1QgPQQ",
                youtubeVideoId = "yh6lt1QgPQQ"
            )

            reconciler.recordRules(
                listOf(
                    buildRuleFromTarget(RestoredContainerType.PLAYLIST, "Rock Favorites", meinLandTarget, 0),
                    buildRuleFromTarget(RestoredContainerType.PLAYLIST, "Rock Favorites", laichzeitTarget, 1),
                    buildRuleFromTarget(RestoredContainerType.PLAYLIST, "Driving Mix", meinLandTarget, 0)
                )
            )
            reconciler.reconcileAllRules()

            // Before downloading yt_6iaxDxHUWP8, local_old999 stub is in both playlists
            assertEquals(listOf("local_old999"), fakeDao.getPlaylistCrossRefs(p1).map { it.mediaId })
            assertEquals(listOf("local_old999"), fakeDao.getPlaylistCrossRefs(p2).map { it.mediaId })

            // Now user searches/caches/downloads Mein Land & Laichzeit from YouTube (with valid offline files)
            val tempMeinLand = java.io.File.createTempFile("mein_land", ".mp4").apply {
                writeBytes(ByteArray(64) { 1 })
                deleteOnExit()
            }
            val tempLaichzeit = java.io.File.createTempFile("laichzeit", ".mp4").apply {
                writeBytes(ByteArray(64) { 2 })
                deleteOnExit()
            }
            val ytMeinLand = com.example.data.model.MediaItemEntity(
                id = "yt_6iaxDxHUWP8",
                title = "Rammstein - Mein Land (Official 4K Video)",
                channelName = "Rammstein Official",
                sourceUrl = "https://www.youtube.com/watch?v=6iaxDxHUWP8",
                youtubeVideoId = "6iaxDxHUWP8",
                downloadStatus = com.example.data.model.DownloadStatus.COMPLETED,
                localVideoPath = tempMeinLand.absolutePath
            )
            val ytLaichzeit = com.example.data.model.MediaItemEntity(
                id = "yt_yh6lt1QgPQQ",
                title = "Laichzeit",
                channelName = "Rammstein Official",
                sourceUrl = "https://www.youtube.com/watch?v=yh6lt1QgPQQ",
                youtubeVideoId = "yh6lt1QgPQQ",
                downloadStatus = com.example.data.model.DownloadStatus.COMPLETED,
                localVideoPath = tempLaichzeit.absolutePath
            )

            assertTrue(scoreEntityMatchForRule(ytMeinLand, ruleStore.getRules()[0]) > scoreEntityMatchForRule(deadStub, ruleStore.getRules()[0]))

            fakeDao.upsertMedia(ytMeinLand)
            reconciler.reconcileForMedia(ytMeinLand)
            fakeDao.upsertMedia(ytLaichzeit)
            reconciler.reconcileForMedia(ytLaichzeit)

            assertEquals(listOf("yt_6iaxDxHUWP8", "yt_yh6lt1QgPQQ"), fakeDao.getPlaylistCrossRefs(p1).map { it.mediaId })
            assertEquals(listOf("yt_6iaxDxHUWP8"), fakeDao.getPlaylistCrossRefs(p2).map { it.mediaId })
        }

    @Test
    fun backgroundWebCaptureHelpers_detectUsablePlayerResponseFormatsAndTargetUrls() {
        val sabrOnlyJson = """
            {
              "streamingData": {
                "adaptiveFormats": [
                  { "itag": 136, "mimeType": "video/mp4", "width": 1280, "height": 720 }
                ]
              }
            }
        """.trimIndent()
        val directUrlJson = """
            {
              "streamingData": {
                "formats": [
                  { "itag": 18, "url": "https://rr3---sn-example.googlevideo.com/videoplayback?itag=18" }
                ]
              }
            }
        """.trimIndent()
        val cipherJson = """
            {
              "streamingData": {
                "adaptiveFormats": [
                  { "itag": 140, "signatureCipher": "s=abc&sp=sig&url=https%3A%2F%2Fexample.com" }
                ]
              }
            }
        """.trimIndent()

        assertFalse(com.example.data.remote.playerResponseJsonHasDirectOrCipherFormats(null))
        assertFalse(com.example.data.remote.playerResponseJsonHasDirectOrCipherFormats(sabrOnlyJson))
        assertTrue(com.example.data.remote.playerResponseJsonHasDirectOrCipherFormats(directUrlJson))
        assertTrue(com.example.data.remote.playerResponseJsonHasDirectOrCipherFormats(cipherJson))

        assertFalse(com.example.data.remote.isBackgroundWebCaptureUrlTarget("about:blank", "w-hOaSM_RWk"))
        assertFalse(com.example.data.remote.isBackgroundWebCaptureUrlTarget("https://m.youtube.com/watch?v=OTHER123", "w-hOaSM_RWk"))
        assertTrue(com.example.data.remote.isBackgroundWebCaptureUrlTarget("https://m.youtube.com/watch?v=w-hOaSM_RWk", "w-hOaSM_RWk"))
    }

    @Test
    fun storageUsageBreakdown_computesFractionsDeviceSharesAndClamping() {
        val heavy = listOf(
            com.example.data.media.StorageHeavyItem(
                clipId = "yt_1",
                title = "Big Concert 4K",
                channelName = "Live",
                category = com.example.data.media.StorageItemCategory.VIDEO,
                bytes = 600L * 1024L * 1024L
            ),
            com.example.data.media.StorageHeavyItem(
                clipId = "yt_2",
                title = "Cached Mix",
                channelName = "DJ",
                category = com.example.data.media.StorageItemCategory.CACHE,
                bytes = 300L * 1024L * 1024L,
                isPinned = true
            )
        )
        val gb = 1024L * 1024L * 1024L
        val breakdown = com.example.data.media.computeStorageUsageBreakdown(
            offlineVideosBytes = 600L * 1024L * 1024L,
            offlineAudioBytes = 100L * 1024L * 1024L,
            cacheBytes = 300L * 1024L * 1024L,
            maxCacheSizeGb = 2,
            offlineVideosCount = 3,
            offlineAudioCount = 5,
            cachedClipsCount = 2,
            pinnedCacheBytes = 400L * 1024L * 1024L, // deliberately > cacheBytes to test clamping
            pinnedCacheCount = 1,
            deviceTotalBytes = 64L * gb,
            deviceAvailableBytes = 40L * gb,
            topLargestItems = heavy
        )

        assertEquals(1000L * 1024L * 1024L, breakdown.totalUsedBytes)
        assertEquals(0.60f, breakdown.videosFractionOfApp, 0.001f)
        assertEquals(0.10f, breakdown.audioFractionOfApp, 0.001f)
        assertEquals(0.30f, breakdown.cacheFractionOfApp, 0.001f)
        // Pinned cache clamped to cacheBytes, so unpinned/cleanable is 0
        assertEquals(300L * 1024L * 1024L, breakdown.pinnedCacheBytes)
        assertEquals(0L, breakdown.unpinnedCacheBytes)
        assertEquals(24L * gb, breakdown.deviceUsedBytes)
        assertEquals(2, breakdown.topLargestItems.size)
        assertTrue(breakdown.appShareOfDevice > 0f && breakdown.otherAppsShareOfDevice > 0f)
        assertFalse(breakdown.isCacheLimitReached)

        val empty = com.example.data.media.computeStorageUsageBreakdown(
            offlineVideosBytes = -10L,
            offlineAudioBytes = 0L,
            cacheBytes = 0L,
            maxCacheSizeGb = 0
        )
        assertEquals(0L, empty.totalUsedBytes)
        assertEquals(0f, empty.videosFractionOfApp, 0.0001f)
        assertEquals(0f, empty.audioFractionOfApp, 0.0001f)
        assertEquals(0f, empty.cacheFractionOfApp, 0.0001f)
        assertTrue(empty.isCacheUnlimited)
    }

    @Test
    fun smartStoragePolicy_thresholdAndThirtyDayExpiration_respectsPinsAndActiveJobs() {
        val gb = 1024L * 1024L * 1024L
        val dayMs = 24L * 60L * 60L * 1000L
        val nowMs = 2_000_000_000_000L

        // Bounded cache >= 85% triggers even if device has plenty of free space
        assertTrue(
            com.example.data.media.isStorageOverCapacityThreshold(
                cacheBytes = 850L * 1024L * 1024L,
                maxCacheBytes = 1000L * 1024L * 1024L,
                deviceTotalBytes = 100L * gb,
                deviceAvailableBytes = 80L * gb
            )
        )

        // Device >= 85% used triggers even if cache cap is unlimited
        assertTrue(
            com.example.data.media.isStorageOverCapacityThreshold(
                cacheBytes = 10L * 1024L * 1024L,
                maxCacheBytes = Long.MAX_VALUE,
                deviceTotalBytes = 100L * gb,
                deviceAvailableBytes = 14L * gb
            )
        )

        // Both below 85% -> false
        assertFalse(
            com.example.data.media.isStorageOverCapacityThreshold(
                cacheBytes = 840L * 1024L * 1024L,
                maxCacheBytes = 1000L * 1024L * 1024L,
                deviceTotalBytes = 100L * gb,
                deviceAvailableBytes = 20L * gb
            )
        )

        val timestamps = mapOf(
            "old_unpinned" to (nowMs - 31L * dayMs),
            "old_pinned" to (nowMs - 45L * dayMs),
            "old_active_job" to (nowMs - 60L * dayMs),
            "exact_30_days" to (nowMs - 30L * dayMs),
            "recent" to (nowMs - 5L * dayMs)
        )

        // Under 85% threshold -> nothing expired
        val underThreshold = com.example.data.media.evaluateSmartPolicyExpiredIds(
            cachedTimestamps = timestamps,
            pinnedIds = setOf("old_pinned"),
            activeJobIds = setOf("old_active_job"),
            cacheBytesAfterDupCleanup = 500L * 1024L * 1024L,
            maxCacheSizeGb = 1,
            deviceTotalBytes = 100L * gb,
            deviceAvailableBytes = 50L * gb,
            nowMs = nowMs
        )
        assertTrue(underThreshold.isEmpty())

        // At 85% device capacity -> only strictly > 30 days, unpinned, non-active-job entries removed
        val overThreshold = com.example.data.media.evaluateSmartPolicyExpiredIds(
            cachedTimestamps = timestamps,
            pinnedIds = setOf("old_pinned"),
            activeJobIds = setOf("old_active_job"),
            cacheBytesAfterDupCleanup = 100L * 1024L * 1024L,
            maxCacheSizeGb = 0, // unlimited cache cap
            deviceTotalBytes = 100L * gb,
            deviceAvailableBytes = 15L * gb, // 85% used
            nowMs = nowMs
        )
        assertEquals(setOf("old_unpinned"), overThreshold)

        val policyResult = com.example.data.media.SmartStoragePolicyResult(
            offlineDuplicatesRemoved = 2,
            expiredRemoved = 1,
            triggeredCapacityCleanup = true
        )
        assertEquals(3, policyResult.totalRemoved)

        val overBreakdown = com.example.data.media.computeStorageUsageBreakdown(
            offlineVideosBytes = 0L,
            offlineAudioBytes = 0L,
            cacheBytes = 900L * 1024L * 1024L,
            maxCacheSizeGb = 1,
            deviceTotalBytes = 100L * gb,
            deviceAvailableBytes = 70L * gb
        )
        assertTrue(overBreakdown.isOverSmartCapacityThreshold)

        val backup = AppSettingsBackup(
            themePreference = "SYSTEM",
            audioQualityKbps = 192,
            autoExtractAudioOnDownload = false,
            audioAnimationMode = "WAVEFORM",
            backgroundPlaybackEnabled = true,
            audioVisualizerStyle = "BARS",
            smartStoragePolicyEnabled = false,
            recentSearches = emptyList(),
            youtubeCookieHeader = null
        )
        val jsonCodec = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val decoded = jsonCodec.decodeFromString<AppSettingsBackup>(
            jsonCodec.encodeToString(AppSettingsBackup.serializer(), backup)
        )
        assertFalse(decoded.smartStoragePolicyEnabled)
    }

    @Test
    fun streamTransferRecovery_resumesUnexpectedEndOfStreamAndShortReadsViaRange() {
        // ProtocolException("unexpected end of stream") & EOF/timeouts are retryable
        assertTrue(
            com.example.data.media.isRetryableStreamTransferException(
                java.net.ProtocolException("unexpected end of stream")
            )
        )
        assertTrue(
            com.example.data.media.isRetryableStreamTransferException(
                java.io.EOFException("Premature EOF")
            )
        )
        assertTrue(
            com.example.data.media.isRetryableStreamTransferException(
                java.net.SocketTimeoutException("Read timed out")
            )
        )
        assertFalse(
            com.example.data.media.isRetryableStreamTransferException(
                IllegalArgumentException("Malformed URL")
            )
        )

        // Raw stream cut off mid-transfer after 8.5 MB resumes from exact byte offset
        val midDropPlan = com.example.data.media.computeRangeResumeState(
            writtenBytes = 8_500_000L,
            knownTotalBytes = 22_000_000L,
            hadTransferError = true,
            usedUmp = false
        )
        assertTrue(midDropPlan.shouldResumeWithRange)
        assertEquals(8_500_000L, midDropPlan.resumeOffset)

        // Silent premature EOF (no exception, but fewer bytes than Content-Length) resumes via Range
        val shortReadPlan = com.example.data.media.computeRangeResumeState(
            writtenBytes = 10_000_000L,
            knownTotalBytes = 22_000_000L,
            hadTransferError = false,
            usedUmp = false
        )
        assertTrue(shortReadPlan.shouldResumeWithRange)
        assertEquals(10_000_000L, shortReadPlan.resumeOffset)

        // Complete raw download -> no Range resume needed
        val completePlan = com.example.data.media.computeRangeResumeState(
            writtenBytes = 22_000_000L,
            knownTotalBytes = 22_000_000L,
            hadTransferError = false,
            usedUmp = false
        )
        assertFalse(completePlan.shouldResumeWithRange)
        assertEquals(0L, completePlan.resumeOffset)

        // UMP stream error restarts cleanly from offset 0
        val umpPlan = com.example.data.media.computeRangeResumeState(
            writtenBytes = 4_000_000L,
            knownTotalBytes = 22_000_000L,
            hadTransferError = true,
            usedUmp = true
        )
        assertTrue(umpPlan.shouldResumeWithRange)
        assertEquals(0L, umpPlan.resumeOffset)
    }

    @Test
    fun streamRecoveryAndBackgroundWebCaptureHelpers_workAsExpected() {
        val withPot = "https://rr2---sn-ux.googlevideo.com/videoplayback?itag=18&pot=abc123&mime=video%2Fmp4#frag"
        assertEquals(
            "https://rr2---sn-ux.googlevideo.com/videoplayback?itag=18&mime=video%2Fmp4#frag",
            com.example.data.remote.YouTubeFeedService.stripUrlQueryParam(withPot, "pot")
        )
        val onlyPot = "https://rr2---sn-ux.googlevideo.com/videoplayback?pot=abc123"
        assertEquals(
            "https://rr2---sn-ux.googlevideo.com/videoplayback",
            com.example.data.remote.YouTubeFeedService.stripUrlQueryParam(onlyPot, "pot")
        )
        val noPot = "https://rr2---sn-ux.googlevideo.com/videoplayback?itag=18"
        assertEquals(
            noPot,
            com.example.data.remote.YouTubeFeedService.stripUrlQueryParam(noPot, "pot")
        )

        assertTrue(com.example.data.remote.shouldBlockBackgroundWebNavigation("intent://m.youtube.com/watch?v=cNQclF9oHbw#Intent;end"))
        assertTrue(com.example.data.remote.shouldBlockBackgroundWebNavigation("vnd.youtube:cNQclF9oHbw"))
        assertFalse(com.example.data.remote.shouldBlockBackgroundWebNavigation("https://m.youtube.com/watch?v=cNQclF9oHbw"))
        assertFalse(com.example.data.remote.shouldBlockBackgroundWebNavigation("about:blank"))

        assertTrue(com.example.data.remote.shouldInjectConsentScript("https://consent.youtube.com/m?continue=https://m.youtube.com"))
        assertTrue(com.example.data.remote.shouldInjectConsentScript("https://consent.google.com/ml"))
        assertTrue(com.example.data.remote.shouldInjectConsentScript("https://accounts.google.com/ServiceLogin"))
        assertFalse(com.example.data.remote.shouldInjectConsentScript("https://example.org/test"))

        assertEquals(
            "m.youtube.com/watch?v=cNQclF9oHbw",
            com.example.data.remote.summarizeCaptureUrlForTrace("https://m.youtube.com/watch?v=cNQclF9oHbw&bpctr=9999999999")
        )
        assertEquals(
            "consent.youtube.com/m",
            com.example.data.remote.summarizeCaptureUrlForTrace("https://consent.youtube.com/m?continue=abc")
        )

        val targets = com.example.data.remote.buildBackgroundWebCaptureTargetUrls("cNQclF9oHbw")
        assertEquals(2, targets.size)
        assertTrue(targets[0].first.startsWith("https://m.youtube.com/watch?v=cNQclF9oHbw"))
        assertTrue(targets[1].first.startsWith("https://www.youtube.com/watch?v=cNQclF9oHbw"))
        assertTrue(targets[1].second.contains("Windows NT"))
    }

    @Test
    fun queryRangeAndChunkRecoveryHelpers_workAsExpected() {
        assertEquals(
            21_543_210L,
            com.example.data.media.parseClenFromUrl("https://rr4.googlevideo.com/videoplayback?itag=18&clen=21543210&mime=video%2Fmp4")
        )
        assertEquals(
            -1L,
            com.example.data.media.parseClenFromUrl("https://rr4.googlevideo.com/videoplayback?itag=18")
        )

        val rawUrl = "https://rr4.googlevideo.com/videoplayback?itag=18&range=0-1023&mime=video%2Fmp4#frag"
        assertEquals(
            "https://rr4.googlevideo.com/videoplayback?itag=18&mime=video%2Fmp4&range=2097152-3145727#frag",
            com.example.data.media.buildGoogleVideoRangeUrl(rawUrl, 2_097_152L, 3_145_727L)
        )

        val twoMb = 2L * 1024L * 1024L
        val oneMb = 1024L * 1024L
        val halfMb = 512L * 1024L
        val quarterMb = 256L * 1024L
        val eighthMb = 128L * 1024L
        val sixteenthMb = 64L * 1024L
        assertEquals(oneMb, com.example.data.media.computeNextChunkSize(twoMb, shrink = true))
        assertEquals(halfMb, com.example.data.media.computeNextChunkSize(oneMb, shrink = true))
        assertEquals(quarterMb, com.example.data.media.computeNextChunkSize(halfMb, shrink = true))
        assertEquals(eighthMb, com.example.data.media.computeNextChunkSize(quarterMb, shrink = true))
        assertEquals(sixteenthMb, com.example.data.media.computeNextChunkSize(eighthMb, shrink = true))
        assertEquals(sixteenthMb, com.example.data.media.computeNextChunkSize(sixteenthMb, shrink = true))
        assertEquals(twoMb, com.example.data.media.computeNextChunkSize(twoMb, shrink = false))

        // Strict query-range vs header-range alternation
        assertTrue(com.example.data.media.shouldUseQueryRangeForAttempt(true, false, false, 0))
        assertFalse(com.example.data.media.shouldUseQueryRangeForAttempt(true, false, false, 1))
        assertTrue(com.example.data.media.shouldUseQueryRangeForAttempt(true, false, false, 2))
        assertFalse(com.example.data.media.shouldUseQueryRangeForAttempt(true, false, false, 3))
        assertFalse(com.example.data.media.shouldUseQueryRangeForAttempt(true, true, false, 0))
        assertFalse(com.example.data.media.shouldUseQueryRangeForAttempt(false, false, false, 0))
        assertFalse(com.example.data.media.shouldUseQueryRangeForAttempt(true, false, true, 0))

        // Alternate googlevideo CDN host generation (fallback_host first + sibling rr1..rr5)
        val gvUrl = "https://rr4---sn-uxaxiv0nxx5q-nv4z.googlevideo.com/videoplayback?itag=18&fallback_host=rr9---sn-uxaxiv0nxx5q-nv4z.googlevideo.com&clen=9858844"
        val alts = com.example.data.media.buildAlternateGoogleVideoUrls(gvUrl, maxAlternates = 5)
        assertEquals(5, alts.size)
        assertTrue(alts[0].startsWith("https://rr9---sn-uxaxiv0nxx5q-nv4z.googlevideo.com/videoplayback?"))
        assertTrue(alts.any { it.startsWith("https://rr1---sn-uxaxiv0nxx5q-nv4z.googlevideo.com/") })
        assertTrue(alts.any { it.startsWith("https://rr2---sn-uxaxiv0nxx5q-nv4z.googlevideo.com/") })
        assertTrue(alts.none { it.startsWith("https://rr4---sn-uxaxiv0nxx5q-nv4z.googlevideo.com/") })

        // Reject unsafe non-googlevideo fallback_host
        val evilUrl = "https://rr4---sn-uxaxiv0nxx5q-nv4z.googlevideo.com/videoplayback?fallback_host=evil.example.com"
        val evilAlts = com.example.data.media.buildAlternateGoogleVideoUrls(evilUrl, maxAlternates = 5)
        assertTrue(evilAlts.isNotEmpty())
        assertTrue(evilAlts.none { java.net.URI(it).host.equals("evil.example.com", true) })
        assertTrue(evilAlts.all { java.net.URI(it).host.endsWith(".googlevideo.com", true) })
    }

    @Test
    fun selectPreferredFailureMessage_preservesDownloadErrorsOverExclusionBlocks() {
        assertEquals(
            "unexpected end of stream [InnerTube (TVHTML5)] (all fallback streams also failed)",
            com.example.data.media.selectPreferredFailureMessage(
                finalErrorMessage = "Direct stream blocked (No playable format available for this stream.).",
                lastDownloadErrorMessage = "unexpected end of stream",
                lastDownloadSourceLabel = "InnerTube (TVHTML5)"
            )
        )
        assertEquals(
            "HTTP 403 Forbidden",
            com.example.data.media.selectPreferredFailureMessage(
                finalErrorMessage = "HTTP 403 Forbidden",
                lastDownloadErrorMessage = "unexpected end of stream",
                lastDownloadSourceLabel = "InnerTube (MWEB)"
            )
        )
        assertEquals(
            "Direct stream blocked (No playable format available for this stream.).",
            com.example.data.media.selectPreferredFailureMessage(
                finalErrorMessage = "Direct stream blocked (No playable format available for this stream.).",
                lastDownloadErrorMessage = null,
                lastDownloadSourceLabel = null
            )
        )
    }

    @Test
    fun appErrorLogger_ringBufferTruncationSerializationAndFormatting_workAsExpected() {
        val longTrace = "at com.example.Foo.bar(Foo.kt:1)\n".repeat(400)
        val truncated = com.example.data.media.truncateStackTrace(longTrace, maxChars = 500)
        assertTrue(truncated.length <= 500)
        assertTrue(truncated.contains("[truncated"))

        var list = emptyList<com.example.data.media.AppErrorLogEntry>()
        for (i in 1..60) {
            list = com.example.data.media.appendErrorLogEntry(
                existing = list,
                entry = com.example.data.media.AppErrorLogEntry(
                    id = "err_$i",
                    category = if (i == 60) {
                        com.example.data.media.AppErrorCategory.CRASH
                    } else {
                        com.example.data.media.AppErrorCategory.PLAYBACK
                    },
                    title = "Error $i",
                    message = "Boom $i",
                    stackTrace = longTrace,
                    contextDetails = "ctx_$i",
                    timestampMs = 1_700_000_000_000L + i * 1000L
                ),
                maxEntries = 50,
                maxStackChars = 600
            )
        }
        assertEquals(50, list.size)
        assertEquals("err_60", list.first().id)
        assertEquals("err_11", list.last().id)
        assertTrue(list.first().stackTrace.length <= 600)

        // Updating an entry with the same dedupe ID moves it to the top without increasing size
        val updated = com.example.data.media.appendErrorLogEntry(
            existing = list,
            entry = list.last().copy(message = "Updated Boom"),
            maxEntries = 50,
            maxStackChars = 600
        )
        assertEquals(50, updated.size)
        assertEquals("err_11", updated.first().id)
        assertEquals("Updated Boom", updated.first().message)

        // JSON round-trip
        val encoded = com.example.data.media.encodeErrorLogEntries(updated.take(3))
        val decoded = com.example.data.media.decodeErrorLogEntries(encoded)
        assertEquals(updated.take(3), decoded)
        assertTrue(com.example.data.media.decodeErrorLogEntries("{corrupt").isEmpty())

        // Report formatting includes environment header, category, stack trace, and combined entries
        val env = "App: OfflineVideoTube 1.1 (2) | Device: Pixel | Android 15 (API 35) | Network: Wi-Fi"
        val singleReport = com.example.data.media.formatAppErrorEntryReport(list.first(), env)
        assertTrue(singleReport.contains(env))
        assertTrue(singleReport.contains("Category: Crash"))
        assertTrue(singleReport.contains("Boom 60"))
        assertTrue(singleReport.contains("--- Stack Trace ---"))

        val dlEntry = com.example.data.media.CacheDownloadDiagnosticEntry(
            clipId = "yt_abc",
            title = "Test Clip",
            stage = com.example.data.media.CacheDownloadStage.FAILED,
            statusHeadline = "Failed",
            errorMessage = "Network reset"
        )
        val dlReport = com.example.data.media.formatAllDiagnosticsReport(listOf(dlEntry), env)
        assertTrue(dlReport.contains(env))
        assertTrue(dlReport.contains("Test Clip"))

        val combined = com.example.data.media.formatCombinedDiagnosticsReport(
            downloadEntries = listOf(dlEntry),
            appErrors = listOf(list.first()),
            environmentHeader = env
        )
        assertTrue(combined.contains(env))
        assertTrue(combined.contains("OfflineVideoTube App Error & Crash Log"))
        assertTrue(combined.contains("OfflineVideoTube Cache & Download Diagnostics"))
        assertTrue(combined.contains("Crashes: 1"))
    }

    @Test
    fun isNonMediaUiAssetUrl_rejectsYouTubeStaticAssetsAndAllowsRealStreams() {
        assertTrue(
            com.example.data.remote.isNonMediaUiAssetUrl(
                "https://www.youtube.com/s/search/audio/failure.mp3"
            )
        )
        assertTrue(
            com.example.data.remote.isNonMediaUiAssetUrl(
                "https://m.youtube.com/s/search/audio/success.mp3?v=2"
            )
        )
        assertTrue(
            com.example.data.remote.isNonMediaUiAssetUrl(
                "https://www.youtube.com/s/player/abc123/base.js"
            )
        )
        assertTrue(
            com.example.data.remote.isNonMediaUiAssetUrl(
                "https://www.youtube.com/audio/sfx.mp3"
            )
        )
        assertTrue(
            com.example.data.remote.sanitizeCapturedStreamUrl(
                "https://www.youtube.com/s/search/audio/failure.mp3"
            ) == null
        )
        assertTrue(
            com.example.data.remote.classifyCapturedStreamCandidate(
                "https://www.youtube.com/s/search/audio/failure.mp3"
            ) == null
        )

        // Real streams must remain allowed
        assertFalse(
            com.example.data.remote.isNonMediaUiAssetUrl(
                "https://rr1---sn-uxaxiv0nxx5q-nv4l.googlevideo.com/videoplayback?itag=18&mime=video/mp4"
            )
        )
        assertFalse(
            com.example.data.remote.isNonMediaUiAssetUrl(
                "https://cdn.example.com/media/track.mp3"
            )
        )
        assertFalse(
            com.example.data.remote.isNonMediaUiAssetUrl(
                "https://inv.example.org/latest_version?id=3Y4MWULrLto&itag=18&local=true"
            )
        )
    }

    @Test
    fun retryQueueManager_upsertSerializeAndNetworkResume_workAsExpected() {
        val sampleClip = com.example.data.model.YouTubeFeedClip(
            id = "yt_abc123",
            title = "Sample Clip",
            channelName = "Test Channel",
            sourceUrl = "https://www.youtube.com/watch?v=abc123",
            youtubeVideoId = "abc123",
            thumbnailUrl = "https://i.ytimg.com/vi/abc123/hqdefault.jpg",
            durationSeconds = 215L
        )
        val localClip = sampleClip.copy(id = "local_999")

        // Local/trimmed clips are ignored
        val afterLocal = com.example.data.media.upsertRetryQueueEntry(
            existing = emptyList(),
            clip = localClip,
            autoSaveToStorage = true,
            autoExtractAudio = false,
            preferAudioOnly = false,
            errorMessage = "fail"
        )
        assertTrue(afterLocal.isEmpty())

        // Upsert increments retryCount and keeps latest error/options
        val first = com.example.data.media.upsertRetryQueueEntry(
            existing = emptyList(),
            clip = sampleClip,
            autoSaveToStorage = true,
            autoExtractAudio = false,
            preferAudioOnly = false,
            errorMessage = "timeout 1",
            nowMs = 1000L
        )
        assertEquals(1, first.size)
        assertEquals(1, first.first().retryCount)

        val second = com.example.data.media.upsertRetryQueueEntry(
            existing = first,
            clip = sampleClip,
            autoSaveToStorage = true,
            autoExtractAudio = false,
            preferAudioOnly = true,
            errorMessage = "timeout 2",
            nowMs = 2000L
        )
        assertEquals(1, second.size)
        assertEquals(2, second.first().retryCount)
        assertTrue(second.first().preferAudioOnly)
        assertEquals("timeout 2", second.first().lastError)
        assertEquals(1000L, second.first().queuedAtMs)

        // Cap auto-retries at maxAutoAttempts
        val third = com.example.data.media.upsertRetryQueueEntry(
            existing = second,
            clip = sampleClip,
            autoSaveToStorage = true,
            autoExtractAudio = false,
            preferAudioOnly = true,
            errorMessage = "timeout 3"
        )
        assertTrue(com.example.data.media.selectEligibleAutoRetryEntries(second, maxAutoAttempts = 3).isNotEmpty())
        assertTrue(com.example.data.media.selectEligibleAutoRetryEntries(third, maxAutoAttempts = 3).isEmpty())

        // Serialization round-trip
        val encoded = com.example.data.media.encodeRetryQueueEntries(third)
        val decoded = com.example.data.media.decodeRetryQueueEntries(encoded)
        assertEquals(third, decoded)
        assertTrue(com.example.data.media.decodeRetryQueueEntries("{bad").isEmpty())

        // Network-change auto-resume gating
        assertTrue(
            com.example.data.media.shouldAutoResumeOnNetworkChange(
                previousSignature = null,
                currentSignature = "1:WIFI",
                isValidatedInternet = true,
                hasPendingAutoEntries = true,
                autoResumeEnabled = true
            )
        )
        assertTrue(
            com.example.data.media.shouldAutoResumeOnNetworkChange(
                previousSignature = "1:WIFI",
                currentSignature = "2:CELLULAR",
                isValidatedInternet = true,
                hasPendingAutoEntries = true,
                autoResumeEnabled = true
            )
        )
        assertFalse(
            com.example.data.media.shouldAutoResumeOnNetworkChange(
                previousSignature = "1:WIFI",
                currentSignature = "1:WIFI",
                isValidatedInternet = true,
                hasPendingAutoEntries = true,
                autoResumeEnabled = true
            )
        )
        assertFalse(
            com.example.data.media.shouldAutoResumeOnNetworkChange(
                previousSignature = "1:WIFI",
                currentSignature = "2:CELLULAR",
                isValidatedInternet = false,
                hasPendingAutoEntries = true,
                autoResumeEnabled = true
            )
        )
        assertFalse(
            com.example.data.media.shouldAutoResumeOnNetworkChange(
                previousSignature = "1:WIFI",
                currentSignature = "2:CELLULAR",
                isValidatedInternet = true,
                hasPendingAutoEntries = true,
                autoResumeEnabled = false
            )
        )
    }

    @Test
    fun downloadQualityAndAdaptiveHeightScoring_workAsExpected() {
        assertEquals(com.example.data.local.DownloadQuality.AUTO, com.example.data.local.DownloadQuality.fromId(null))
        assertEquals(com.example.data.local.DownloadQuality.AUTO, com.example.data.local.DownloadQuality.fromId("unknown"))
        assertEquals(com.example.data.local.DownloadQuality.Q_720P, com.example.data.local.DownloadQuality.fromId("720p"))
        assertEquals(com.example.data.local.DownloadQuality.Q_480P, com.example.data.local.DownloadQuality.fromId("480P"))
        assertEquals(com.example.data.local.DownloadQuality.Q_360P, com.example.data.local.DownloadQuality.fromId("360p"))
        assertEquals(com.example.data.local.DownloadQuality.AUDIO_ONLY, com.example.data.local.DownloadQuality.fromId("audio"))

        // Auto prefers <= 720p highest
        assertTrue(
            com.example.data.remote.scoreAdaptiveVideoHeight(720, 0) >
                com.example.data.remote.scoreAdaptiveVideoHeight(480, 0)
        )
        // Cap at 480p prefers 480p over 720p and 360p
        assertTrue(
            com.example.data.remote.scoreAdaptiveVideoHeight(480, 480) >
                com.example.data.remote.scoreAdaptiveVideoHeight(720, 480)
        )
        assertTrue(
            com.example.data.remote.scoreAdaptiveVideoHeight(480, 480) >
                com.example.data.remote.scoreAdaptiveVideoHeight(360, 480)
        )
        // Cap at 360p prefers 360p over 720p
        assertTrue(
            com.example.data.remote.scoreAdaptiveVideoHeight(360, 360) >
                com.example.data.remote.scoreAdaptiveVideoHeight(720, 360)
        )
    }

    @Test
    fun findLibraryCleanupCandidates_detectsBrokenAndDuplicateEntriesAndKeepsHealthiest() {
        val existingHealthy = java.io.File.createTempFile("cleanup_ok", ".mp4").apply {
            writeBytes(ByteArray(1024) { 1 })
            deleteOnExit()
        }
        val existingSmall = java.io.File.createTempFile("cleanup_small", ".mp4").apply {
            writeBytes(ByteArray(256) { 2 })
            deleteOnExit()
        }
        val missingFile = "/tmp/does_not_exist_${System.nanoTime()}.mp4"

        val items = listOf(
            // Broken missing file
            com.example.data.model.MediaItemEntity(
                id = "yt_missing01",
                title = "Missing Video",
                channelName = "Chan",
                sourceUrl = "https://www.youtube.com/watch?v=missing01",
                localVideoPath = missingFile,
                downloadStatus = com.example.data.model.DownloadStatus.COMPLETED,
                downloadedBytes = 5_000_000L
            ),
            // Duplicate YouTube ID: keep video+audio copy, flag smaller copy
            com.example.data.model.MediaItemEntity(
                id = "yt_dupABC12345",
                title = "Song One (Official)",
                channelName = "Artist A",
                sourceUrl = "https://www.youtube.com/watch?v=dupABC12345",
                youtubeVideoId = "dupABC12345",
                localVideoPath = existingHealthy.absolutePath,
                localAudioPath = existingHealthy.absolutePath,
                downloadStatus = com.example.data.model.DownloadStatus.COMPLETED,
                audioExtractionStatus = com.example.data.model.ExtractionStatus.COMPLETED,
                downloadedBytes = 10_000_000L
            ),
            com.example.data.model.MediaItemEntity(
                id = "local_dup_copy",
                title = "Song One",
                channelName = "Artist A",
                sourceUrl = "https://youtu.be/dupABC12345",
                localVideoPath = existingSmall.absolutePath,
                downloadStatus = com.example.data.model.DownloadStatus.COMPLETED,
                downloadedBytes = 3_000_000L
            ),
            // User-created cut_ trim must NOT be flagged as duplicate
            com.example.data.model.MediaItemEntity(
                id = "cut_ringtone_1",
                title = "Song One",
                channelName = "Artist A",
                sourceUrl = "",
                localAudioPath = existingSmall.absolutePath,
                audioExtractionStatus = com.example.data.model.ExtractionStatus.COMPLETED,
                downloadedBytes = 500_000L
            )
        )

        val candidates = com.example.data.media.findLibraryCleanupCandidates(
            allMedia = items,
            fileValidator = { file, _, _ -> file != null && file.exists() && file.length() > 0L }
        )

        assertEquals(2, candidates.size)
        val broken = candidates.firstOrNull { it.mediaId == "yt_missing01" }
        val duplicate = candidates.firstOrNull { it.mediaId == "local_dup_copy" }
        assertTrue(broken?.kind == com.example.data.media.CleanupCandidateKind.BROKEN_FILE)
        assertTrue(duplicate?.kind == com.example.data.media.CleanupCandidateKind.DUPLICATE_ENTRY)
        assertEquals("Song One (Official)", duplicate?.keptTitle)
        assertTrue(candidates.none { it.mediaId == "cut_ringtone_1" })
        assertTrue(candidates.none { it.mediaId == "yt_dupABC12345" })
    }

    @Test
    fun miniPlayerWidgetDisplayText_handlesEmptyAndPopulatedSnapshots() {
        val emptySnapshot = com.example.widget.MiniPlayerWidgetSnapshot()
        assertFalse(emptySnapshot.hasTrack)
        assertEquals(
            "Nothing playing" to "Tap to open Offline Video Tube",
            com.example.widget.resolveWidgetDisplayText(
                snapshot = emptySnapshot,
                emptyTitle = "Nothing playing",
                emptySubtitle = "Tap to open Offline Video Tube"
            )
        )

        val noArtistSnapshot = com.example.widget.MiniPlayerWidgetSnapshot(
            mediaId = "yt_12345678901",
            title = "Roadtrip Mix",
            artist = "   ",
            isPlaying = true
        )
        assertTrue(noArtistSnapshot.hasTrack)
        assertEquals(
            "Roadtrip Mix" to "Offline Video Tube",
            com.example.widget.resolveWidgetDisplayText(
                snapshot = noArtistSnapshot,
                emptyTitle = "Nothing playing",
                emptySubtitle = "Tap to open Offline Video Tube"
            )
        )

        val fullSnapshot = com.example.widget.MiniPlayerWidgetSnapshot(
            mediaId = "yt_12345678901",
            title = "Midnight Drive",
            artist = "Synth Channel",
            artworkUri = "https://example.com/thumb.jpg",
            isPlaying = true
        )
        assertEquals(
            "Midnight Drive" to "Synth Channel",
            com.example.widget.resolveWidgetDisplayText(
                snapshot = fullSnapshot,
                emptyTitle = "Nothing playing",
                emptySubtitle = "Tap to open Offline Video Tube"
            )
        )
    }

    @Test
    fun buildSmartPlaylists_groupsPlayableOfflineItemsAndSkipsEmpty() {
        val onlineOnly = com.example.data.model.MediaItemEntity(
            id = "online_1",
            title = "Not Saved",
            channelName = "Ch",
            sourceUrl = "https://youtube.com/watch?v=1",
            durationSeconds = 900L,
            watchedAt = 5000L,
            createdAt = 5000L
        )
        val audioOnlyShort = com.example.data.model.MediaItemEntity(
            id = "audio_1",
            title = "Short MP3",
            channelName = "Ch A",
            sourceUrl = "https://youtube.com/watch?v=2",
            localAudioPath = "/tmp/a1.mp3",
            durationSeconds = 120L,
            watchedAt = 0L,
            createdAt = 2000L
        )
        val videoLong = com.example.data.model.MediaItemEntity(
            id = "video_1",
            title = "Long Talk",
            channelName = "Ch B",
            sourceUrl = "https://youtube.com/watch?v=3",
            localVideoPath = "/tmp/v1.mp4",
            durationSeconds = 780L,
            watchedAt = 4000L,
            createdAt = 3000L
        )

        val smart = com.example.data.media.buildSmartPlaylists(
            listOf(onlineOnly, audioOnlyShort, videoLong)
        )
        val byKind = smart.associateBy { it.kind }

        assertEquals(
            listOf("video_1", "audio_1"),
            byKind[com.example.data.media.SmartPlaylistKind.RECENTLY_ADDED]?.items?.map { it.id }
        )
        assertEquals(
            listOf("video_1"),
            byKind[com.example.data.media.SmartPlaylistKind.RECENTLY_PLAYED]?.items?.map { it.id }
        )
        assertEquals(
            listOf("audio_1"),
            byKind[com.example.data.media.SmartPlaylistKind.AUDIO_ONLY]?.items?.map { it.id }
        )
        assertEquals(true, byKind[com.example.data.media.SmartPlaylistKind.AUDIO_ONLY]?.preferAudioOnly)
        assertEquals(
            listOf("video_1"),
            byKind[com.example.data.media.SmartPlaylistKind.OFFLINE_VIDEOS]?.items?.map { it.id }
        )
        assertEquals(
            listOf("video_1"),
            byKind[com.example.data.media.SmartPlaylistKind.LONG_PLAYS]?.items?.map { it.id }
        )
        assertEquals(
            listOf("audio_1"),
            byKind[com.example.data.media.SmartPlaylistKind.QUICK_CLIPS]?.items?.map { it.id }
        )
        assertTrue(com.example.data.media.buildSmartPlaylists(listOf(onlineOnly)).isEmpty())
    }

    @Test
    fun findBestRingtoneSegment_detectsLoudestWindowAndHandlesEdgeCases() {
        // 100 bins across 100_000 ms (1000 ms per bin). Chorus peak is at bins 50..79.
        val peaks = MutableList(100) { 0.1f }.apply {
            for (i in 50..79) this[i] = 0.95f
        }
        val (startMs, endMs) = com.example.data.media.findBestRingtoneSegment(
            peaks = peaks,
            durationMs = 100_000L,
            targetDurationMs = 30_000L
        )
        assertEquals(30_000L, endMs - startMs)
        assertTrue("Expected chorus near 50s, got $startMs", startMs in 48_000L..52_000L)

        // Short audio returns full span.
        assertEquals(
            0L to 12_000L,
            com.example.data.media.findBestRingtoneSegment(
                peaks = listOf(0.2f, 0.9f),
                durationMs = 12_000L,
                targetDurationMs = 30_000L
            )
        )

        // Empty peaks skips ~15% intro safely.
        val (fallbackStart, fallbackEnd) = com.example.data.media.findBestRingtoneSegment(
            peaks = emptyList(),
            durationMs = 100_000L,
            targetDurationMs = 30_000L
        )
        assertEquals(15_000L, fallbackStart)
        assertEquals(45_000L, fallbackEnd)

        val suggestion = com.example.data.media.buildSmartRingtoneSuggestion(
            peaks = peaks,
            durationMs = 100_000L,
            preset = com.example.data.media.SmartRingtonePreset.ALERT_15S
        )
        assertEquals(15_000L, suggestion.endMs - suggestion.startMs)
        assertTrue(suggestion.averageEnergy > 0.8f)
    }

    @Test
    fun customMirrors_normalizeMergeDirectoryAndBackup() {
        // Normalization handles missing scheme, trailing slash, path/query/fragment, and default ports
        assertEquals(
            "https://invidious.example.com",
            com.example.data.local.normalizeCustomMirrorUrl("  INVIDIOUS.Example.com/watch?v=abc#top  ")
        )
        assertEquals(
            "http://localhost:3000",
            com.example.data.local.normalizeCustomMirrorUrl("http://localhost:3000/api/v1/stats")
        )
        assertEquals(
            "https://piped.example.org",
            com.example.data.local.normalizeCustomMirrorUrl("https://piped.example.org:443/")
        )
        assertEquals(
            "http://my.mirror.local",
            com.example.data.local.normalizeCustomMirrorUrl("http://my.mirror.local:80/")
        )

        // Rejects invalid schemes, credentials, blanks, whitespace, and malformed hosts
        assertNull(com.example.data.local.normalizeCustomMirrorUrl(""))
        assertNull(com.example.data.local.normalizeCustomMirrorUrl("ftp://mirror.example.com"))
        assertNull(com.example.data.local.normalizeCustomMirrorUrl("javascript:alert(1)"))
        assertNull(com.example.data.local.normalizeCustomMirrorUrl("https://user:pass@mirror.example.com"))
        assertNull(com.example.data.local.normalizeCustomMirrorUrl("not a url"))
        assertNull(com.example.data.local.normalizeCustomMirrorUrl("justword"))

        assertEquals("Piped", com.example.data.local.normalizeCustomMirrorKind("piped"))
        assertEquals("Cobalt", com.example.data.local.normalizeCustomMirrorKind("COBALT"))
        assertEquals("Invidious", com.example.data.local.normalizeCustomMirrorKind("unknown"))

        // Merging deduplicates by origin and updates kind while keeping newest first
        val first = com.example.data.local.mergeCustomMirror(
            emptyList(),
            "piped.myhost.org/",
            "Piped"
        )!!
        assertEquals(
            listOf(com.example.data.local.CustomMirrorEntry("https://piped.myhost.org", "Piped")),
            first
        )
        val second = com.example.data.local.mergeCustomMirror(
            first,
            "https://inv.myhost.org",
            "Invidious"
        )!!
        val updated = com.example.data.local.mergeCustomMirror(
            second,
            "https://PIPED.myhost.org/streams",
            "Cobalt"
        )!!
        assertEquals(2, updated.size)
        assertEquals("https://piped.myhost.org", updated[0].origin)
        assertEquals("Cobalt", updated[0].kind)

        // YouTubeFeedService includes custom mirrors in snapshot and embed URLs by kind
        try {
            feedService.setCustomMirrors(
                listOf(
                    com.example.data.local.CustomMirrorEntry("https://custom-inv.example.test", "Invidious"),
                    com.example.data.local.CustomMirrorEntry("https://custom-piped.example.test", "Piped"),
                    com.example.data.local.CustomMirrorEntry("https://custom-cobalt.example.test", "Cobalt")
                )
            )
            val snapshot = YouTubeFeedService.getMirrorDirectorySnapshot(videoId = "dQw4w9WgXcQ")
            val invEntry = snapshot.entries.firstOrNull { it.origin == "https://custom-inv.example.test" }
            val pipedEntry = snapshot.entries.firstOrNull { it.origin == "https://custom-piped.example.test" }
            assertTrue(invEntry != null && invEntry.isCustom && invEntry.kind == "Invidious")
            assertTrue(pipedEntry != null && pipedEntry.isCustom && pipedEntry.kind == "Piped")
            val embeds = YouTubeFeedService.buildMirrorEmbedUrls("dQw4w9WgXcQ")
            assertTrue(embeds.any { it.startsWith("https://custom-inv.example.test/embed/dQw4w9WgXcQ") })
            assertTrue(embeds.any { it.startsWith("https://custom-piped.example.test/embed/dQw4w9WgXcQ") })
            assertFalse(embeds.any { it.startsWith("https://custom-cobalt.example.test/") })
        } finally {
            feedService.setCustomMirrors(emptyList())
        }

        // Backup round-trips customMirrors and defaults cleanly when missing
        val jsonCodec = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val backup = AppSettingsBackup(
            themePreference = "SYSTEM",
            audioQualityKbps = 320,
            autoExtractAudioOnDownload = false,
            audioAnimationMode = "ANIMATED",
            backgroundPlaybackEnabled = true,
            audioVisualizerStyle = "Vinyl Video",
            customMirrors = listOf(
                com.example.data.local.CustomMirrorEntry("https://custom-inv.example.test", "Invidious")
            ),
            recentSearches = emptyList(),
            youtubeCookieHeader = null
        )
        val decoded = jsonCodec.decodeFromString<AppSettingsBackup>(jsonCodec.encodeToString(backup))
        assertEquals(backup.customMirrors, decoded.customMirrors)
    }

    @Test
    fun youtubeMusicUrl_extractsIdAndRecognizesPlatform() {
        assertEquals("dQw4w9WgXcQ", feedService.extractYouTubeId("https://music.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", feedService.extractYouTubeId("https://music.youtube.com/track/dQw4w9WgXcQ?si=abc"))

        val clip = kotlinx.coroutines.runBlocking {
            feedService.resolveInputUrl("https://music.youtube.com/watch?v=dQw4w9WgXcQ")
        }
        assertTrue(clip != null)
        assertEquals("yt_dQw4w9WgXcQ", clip?.id)
        assertEquals("YouTube Music", clip?.platformName)
        assertEquals("https://music.youtube.com/watch?v=dQw4w9WgXcQ", clip?.sourceUrl)
    }

    @Test
    fun isLikelyMusicVideoClip_detectsVideosAndAllowsAudio() {
        val officialVideo = YouTubeFeedClip(
            id = "yt_11111111111",
            title = "Blinding Lights (Official Music Video)",
            channelName = "TheWeekndVEVO",
            sourceUrl = "https://www.youtube.com/watch?v=11111111111",
            embedUrl = "",
            platformName = "YouTube",
            youtubeVideoId = "11111111111",
            durationSeconds = 260L
        )
        val mvClip = officialVideo.copy(id = "yt_22222222222", title = "Song Name [MV]")
        val liveClip = officialVideo.copy(id = "yt_33333333333", title = "Song Name (Live at Wembley)")
        val officialAudio = officialVideo.copy(
            id = "yt_44444444444",
            title = "Blinding Lights (Official Audio)",
            channelName = "The Weeknd - Topic"
        )
        val ytmSong = officialVideo.copy(
            id = "yt_55555555555",
            title = "Blinding Lights",
            channelName = "The Weeknd",
            platformName = "YouTube Music"
        )

        assertTrue(YouTubeFeedService.isLikelyMusicVideoClip(officialVideo))
        assertTrue(YouTubeFeedService.isLikelyMusicVideoClip(mvClip))
        assertTrue(YouTubeFeedService.isLikelyMusicVideoClip(liveClip))
        assertFalse(YouTubeFeedService.isLikelyMusicVideoClip(officialAudio))
        assertFalse(YouTubeFeedService.isLikelyMusicVideoClip(ytmSong))
    }

    @Test
    fun rankYouTubeAudioResults_prioritizesAudioAndTopicOverMusicVideos() {
        val musicVideo = YouTubeFeedClip(
            id = "yt_vid00000001",
            title = "Sunset Drive (Official Music Video)",
            channelName = "ArtistVEVO",
            sourceUrl = "https://www.youtube.com/watch?v=vid00000001",
            embedUrl = "",
            platformName = "YouTube",
            youtubeVideoId = "vid00000001",
            durationSeconds = 240L
        )
        val liveClip = YouTubeFeedClip(
            id = "yt_vid00000002",
            title = "Sunset Drive Live at Tokyo",
            channelName = "Artist Concerts",
            sourceUrl = "https://www.youtube.com/watch?v=vid00000002",
            embedUrl = "",
            platformName = "YouTube",
            youtubeVideoId = "vid00000002",
            durationSeconds = 290L
        )
        val officialAudio = YouTubeFeedClip(
            id = "yt_aud00000001",
            title = "Sunset Drive (Official Audio)",
            channelName = "Artist",
            sourceUrl = "https://www.youtube.com/watch?v=aud00000001",
            embedUrl = "",
            platformName = "YouTube",
            youtubeVideoId = "aud00000001",
            durationSeconds = 210L
        )
        val topicTrack = YouTubeFeedClip(
            id = "yt_top00000001",
            title = "Sunset Drive",
            channelName = "Artist - Topic",
            sourceUrl = "https://www.youtube.com/watch?v=top00000001",
            embedUrl = "",
            platformName = "YouTube",
            youtubeVideoId = "top00000001",
            durationSeconds = 205L
        )
        val ytmTrack = YouTubeFeedClip(
            id = "yt_ytm00000001",
            title = "Sunset Drive",
            channelName = "Artist",
            sourceUrl = "https://music.youtube.com/watch?v=ytm00000001",
            embedUrl = "",
            platformName = "YouTube Music",
            youtubeVideoId = "ytm00000001",
            durationSeconds = 205L
        )

        // Input deliberately starts with video clips
        val ranked = YouTubeFeedService.rankYouTubeAudioResults(
            listOf(musicVideo, liveClip, officialAudio, topicTrack, ytmTrack),
            query = "Sunset Drive"
        )
        assertEquals("yt_ytm00000001", ranked[0].id)
        assertEquals("yt_top00000001", ranked[1].id)
        assertEquals("yt_aud00000001", ranked[2].id)
        // Video clips must appear strictly after all audio tracks
        assertTrue(ranked.indexOfFirst { it.id == "yt_vid00000001" } >= 3)
        assertTrue(ranked.indexOfFirst { it.id == "yt_vid00000002" } >= 3)

        // Clean title helper strips common video suffixes
        assertEquals(
            "Sunset Drive",
            YouTubeFeedService.cleanTitleForAudioLookup("Sunset Drive (Official Music Video) [4K]")
        )

        // Explicit live query does not penalize live performance below studio video with lower match
        val liveRanked = YouTubeFeedService.rankYouTubeAudioResults(
            listOf(musicVideo, liveClip),
            query = "Sunset Drive live"
        )
        assertEquals("yt_vid00000002", liveRanked.first().id)
    }

    @Test
    fun parseYouTubeMusicSearchJsonExtended_extractsSongAndContinuation() {
        val sampleJson = """
            {
              "contents": {
                "tabbedSearchResultsRenderer": {
                  "tabs": [{
                    "tabRenderer": {
                      "content": {
                        "sectionListRenderer": {
                          "contents": [{
                            "musicShelfRenderer": {
                              "contents": [{
                                "musicResponsiveListItemRenderer": {
                                  "playlistItemData": { "videoId": "abc123DEF45" },
                                  "thumbnail": {
                                    "musicThumbnailRenderer": {
                                      "thumbnail": {
                                        "thumbnails": [
                                          { "url": "//lh3.googleusercontent.com/cover=w120-h120" }
                                        ]
                                      }
                                    }
                                  },
                                  "flexColumns": [
                                    {
                                      "musicResponsiveListItemFlexColumnRenderer": {
                                        "text": { "runs": [{ "text": "Midnight City" }] }
                                      }
                                    },
                                    {
                                      "musicResponsiveListItemFlexColumnRenderer": {
                                        "text": {
                                          "runs": [
                                            { "text": "Song" },
                                            { "text": " • " },
                                            { "text": "M83" },
                                            { "text": " • " },
                                            { "text": "Hurry Up, We're Dreaming" },
                                            { "text": " • " },
                                            { "text": "4:04" }
                                          ]
                                        }
                                      }
                                    }
                                  ]
                                }
                              }],
                              "continuations": [{
                                "nextContinuationData": { "continuation": "NEXT_YTM_TOKEN_1" }
                              }]
                            }
                          }]
                        }
                      }
                    }
                  }]
                }
              }
            }
        """.trimIndent()

        val parsed = feedService.parseYouTubeMusicSearchJsonExtended(sampleJson)
        assertTrue(parsed.isYtMusic)
        assertEquals("NEXT_YTM_TOKEN_1", parsed.continuationToken)
        assertEquals(1, parsed.clips.size)
        val clip = parsed.clips.first()
        assertEquals("yt_abc123DEF45", clip.id)
        assertEquals("Midnight City", clip.title)
        assertEquals("M83", clip.channelName)
        assertEquals("YouTube Music", clip.platformName)
        assertEquals("https://music.youtube.com/watch?v=abc123DEF45", clip.sourceUrl)
        assertEquals("https://lh3.googleusercontent.com/cover=w120-h120", clip.thumbnailUrl)
        assertEquals(244L, clip.durationSeconds)
        assertEquals("Hurry Up, We're Dreaming", clip.publishedLabel)
    }

    @Test
    fun parsePipedMusicSearchJson_extractsAudioTracks() {
        val sampleJson = """
            {
              "items": [
                {
                  "url": "/watch?v=xyz987ABC12",
                  "title": "Instant Crush",
                  "uploaderName": "Daft Punk",
                  "thumbnail": "https://img.example.test/cover.jpg",
                  "duration": 337
                }
              ]
            }
        """.trimIndent()

        val parsed = feedService.parsePipedMusicSearchJson(sampleJson)
        assertEquals(1, parsed.size)
        val clip = parsed.first()
        assertEquals("yt_xyz987ABC12", clip.id)
        assertEquals("Instant Crush", clip.title)
        assertEquals("Daft Punk", clip.channelName)
        assertEquals("YouTube Music", clip.platformName)
        assertEquals(337L, clip.durationSeconds)
        assertEquals("https://music.youtube.com/watch?v=xyz987ABC12", clip.sourceUrl)
    }

    @Test
    fun permanentBackupFileName_roundTripsEmbeddedMediaId() {
        val videoName = com.example.data.media.buildPermanentBackupFileName(
            title = "Midnight: City / Live?",
            mediaId = "yt_abc123DEF45",
            extension = "mp4"
        )
        assertEquals("Midnight City Live__yt_abc123DEF45.mp4", videoName)
        assertEquals("yt_abc123DEF45", com.example.data.media.extractEmbeddedBackupId(videoName))

        val audioName = com.example.data.media.buildPermanentBackupFileName(
            title = "Acoustic Track",
            mediaId = "cut_9876",
            extension = ".MP3"
        )
        assertEquals("Acoustic Track__cut_9876.mp3", audioName)
        assertEquals("cut_9876", com.example.data.media.extractEmbeddedBackupId(audioName))
    }

    @Test
    fun findBestDiscoveredMatchForBackupClip_prefersExactFileNameThenEmbeddedId() {
        val hint = com.example.data.local.BackupPermanentMediaHint(
            mediaId = "yt_abc123DEF45",
            title = "Midnight City",
            youtubeVideoId = "abc123DEF45",
            videoFileName = "Midnight City__yt_abc123DEF45.mp4"
        )
        val fuzzyMatch = com.example.data.media.DiscoveredOfflineMedia(
            displayName = "Midnight City.mp4",
            extension = "mp4",
            isAudio = false,
            sizeBytes = 1000L,
            locationLabel = "Movies/OfflineVideoTube/Midnight City.mp4"
        )
        val exactMatch = com.example.data.media.DiscoveredOfflineMedia(
            displayName = "Midnight City__yt_abc123DEF45.mp4",
            extension = "mp4",
            isAudio = false,
            sizeBytes = 2500L,
            locationLabel = "Movies/OfflineVideoTube/Midnight City__yt_abc123DEF45.mp4"
        )
        val audioWrongType = com.example.data.media.DiscoveredOfflineMedia(
            displayName = "Midnight City__yt_abc123DEF45.mp3",
            extension = "mp3",
            isAudio = true,
            sizeBytes = 900L,
            locationLabel = "Music/OfflineVideoTube/Midnight City__yt_abc123DEF45.mp3"
        )

        val matched = com.example.data.local.findBestDiscoveredMatchForBackupClip(
            hint = hint,
            discovered = listOf(fuzzyMatch, audioWrongType, exactMatch),
            isAudio = false
        )
        assertEquals("Midnight City__yt_abc123DEF45.mp4", matched?.displayName)

        // When exact filename differs, embedded ID still wins over plain fuzzy title
        val renamedExactId = exactMatch.copy(displayName = "Renamed Track__yt_abc123DEF45.mp4")
        val idMatched = com.example.data.local.findBestDiscoveredMatchForBackupClip(
            hint = hint.copy(videoFileName = "MissingName.mp4"),
            discovered = listOf(fuzzyMatch, renamedExactId),
            isAudio = false
        )
        assertEquals("Renamed Track__yt_abc123DEF45.mp4", idMatched?.displayName)
    }

    @Test
    fun mediaClipBackup_preservesPermanentDownloadMetadataAndSupportsOldBackups() {
        val codec = kotlinx.serialization.json.Json { ignoreUnknownKeys = true }
        val rich = com.example.ui.MediaClipBackup(
            id = "yt_abc123DEF45",
            title = "Midnight City",
            sourceUrl = "https://www.youtube.com/watch?v=abc123DEF45",
            youtubeVideoId = "abc123DEF45",
            wasPreviouslyDownloaded = true,
            downloadStatus = "COMPLETED",
            downloadType = "VIDEO_AND_AUDIO",
            audioExtractionStatus = "COMPLETED",
            downloadedBytes = 12_345_678L,
            totalBytes = 12_345_678L,
            permanentVideoFileName = "Midnight City__yt_abc123DEF45.mp4",
            permanentAudioFileName = "Midnight City__yt_abc123DEF45.mp3",
            savedLocationLabel = "Movies/OfflineVideoTube/Midnight City__yt_abc123DEF45.mp4"
        )
        val decoded = codec.decodeFromString<com.example.ui.MediaClipBackup>(
            codec.encodeToString(com.example.ui.MediaClipBackup.serializer(), rich)
        )
        assertTrue(decoded.wasPreviouslyDownloaded)
        assertEquals("COMPLETED", decoded.downloadStatus)
        assertEquals("Midnight City__yt_abc123DEF45.mp4", decoded.permanentVideoFileName)
        assertEquals("Midnight City__yt_abc123DEF45.mp3", decoded.permanentAudioFileName)
        assertEquals(12_345_678L, decoded.downloadedBytes)

        // Legacy backup JSON without new permanent fields must still decode cleanly
        val legacyJson = """{"id":"yt_old12345678","title":"Legacy Clip"}"""
        val legacyDecoded = codec.decodeFromString<com.example.ui.MediaClipBackup>(legacyJson)
        assertFalse(legacyDecoded.wasPreviouslyDownloaded)
        assertEquals("NONE", legacyDecoded.downloadStatus)
        assertEquals(null, legacyDecoded.permanentVideoFileName)
    }

    @Test
    fun normalizeGitHubRepoSlug_acceptsSlugAndUrlsAndRejectsInvalid() {
        assertEquals("owner/repo", com.example.data.media.normalizeGitHubRepoSlug("owner/repo"))
        assertEquals("owner/repo", com.example.data.media.normalizeGitHubRepoSlug("  https://github.com/owner/repo/  "))
        assertEquals("owner/repo", com.example.data.media.normalizeGitHubRepoSlug("https://github.com/owner/repo.git"))
        assertEquals("owner/repo", com.example.data.media.normalizeGitHubRepoSlug("https://github.com/owner/repo/releases/latest"))
        assertEquals("my-org/offline_tube.app", com.example.data.media.normalizeGitHubRepoSlug("http://www.github.com/my-org/offline_tube.app?tab=readme"))
        assertNull(com.example.data.media.normalizeGitHubRepoSlug(""))
        assertNull(com.example.data.media.normalizeGitHubRepoSlug("just-one-word"))
        assertNull(com.example.data.media.normalizeGitHubRepoSlug("owner/repo with space"))
        assertNull(com.example.data.media.normalizeGitHubRepoSlug("https://github.com/only-owner"))
    }

    @Test
    fun compareVersionNames_handlesPrefixesPreReleasesAndMultiPartVersions() {
        assertTrue(com.example.data.media.compareVersionNames("1.3", "1.2") > 0)
        assertTrue(com.example.data.media.compareVersionNames("v2.0.0", "1.9.9") > 0)
        assertTrue(com.example.data.media.compareVersionNames("1.2.1", "1.2") > 0)
        assertEquals(0, com.example.data.media.compareVersionNames("v1.2.0", "1.2"))
        assertTrue(com.example.data.media.compareVersionNames("1.1.9", "1.2") < 0)
        assertTrue(com.example.data.media.compareVersionNames("1.2-beta1", "1.2") < 0)
        assertTrue(com.example.data.media.compareVersionNames("1.2", "1.2-rc1") > 0)
    }

    @Test
    fun parseGitHubReleaseJson_extractsApkAssetDigestAndHandlesArray() {
        val validDigest = "a".repeat(64)
        val singleJson = """
            {
              "tag_name": "v1.3.0",
              "name": "Offline Video Tube 1.3",
              "body": "Bug fixes and faster caching",
              "html_url": "https://github.com/owner/repo/releases/tag/v1.3.0",
              "published_at": "2026-12-20T10:00:00Z",
              "assets": [
                {
                  "name": "checksums.txt",
                  "browser_download_url": "https://example.com/checksums.txt",
                  "size": 128
                },
                {
                  "name": "OfflineVideoTube-1.3.0.apk",
                  "browser_download_url": "https://github.com/owner/repo/releases/download/v1.3.0/OfflineVideoTube-1.3.0.apk",
                  "size": 18432000,
                  "digest": "sha256:$validDigest"
                }
              ]
            }
        """.trimIndent()

        val parsed = com.example.data.media.parseGitHubReleaseJson(singleJson)
        assertEquals("v1.3.0", parsed?.tagName)
        assertEquals("1.3.0", parsed?.versionName)
        assertEquals("OfflineVideoTube-1.3.0.apk", parsed?.apkName)
        assertEquals(18432000L, parsed?.apkSizeBytes)
        assertEquals(validDigest, parsed?.apkSha256)

        val arrayJson = """
            [
              { "tag_name": "v2.0-draft", "draft": true, "assets": [{"name":"app.apk","browser_download_url":"https://example.com/draft.apk","size":100}] },
              { "tag_name": "v1.4", "draft": false, "assets": [{"name":"app-1.4.apk","browser_download_url":"https://example.com/app-1.4.apk","size":2048}] }
            ]
        """.trimIndent()
        val fromArray = com.example.data.media.parseGitHubReleaseJson(arrayJson)
        assertEquals("v1.4", fromArray?.tagName)
        assertEquals("app-1.4.apk", fromArray?.apkName)
        assertNull(fromArray?.apkSha256)

        val noApkJson = """{"tag_name":"v1.5","assets":[{"name":"source.zip","browser_download_url":"https://example.com/source.zip","size":10}]}"""
        assertNull(com.example.data.media.parseGitHubReleaseJson(noApkJson))
    }

    @Test
    fun stripEmbeddedBackupId_and_normalizeMediaMatchKey_ignorePermanentSuffixes() {
        val rawPermanent = "Papi Hans - Умирам да живея__yt_abc123DEF45.mp4"
        assertEquals("Papi Hans - Умирам да живея", com.example.data.media.stripEmbeddedBackupId(rawPermanent))
        assertEquals(
            normalizeMediaMatchKey("Papi Hans - Умирам да живея"),
            normalizeMediaMatchKey(rawPermanent)
        )
        assertEquals(
            normalizeMediaMatchKey("Night Drive"),
            normalizeMediaMatchKey("Night Drive__local_ab12cd34.mp3")
        )
        // Legitimate short double-underscore suffixes are preserved
        assertEquals("Mix__2024", com.example.data.media.stripEmbeddedBackupId("Mix__2024.mp3"))
    }

    @Test
    fun findExistingOfflineMatchForClip_detectsExactIdYouTubeIdAndNormalizedTitle() {
        val tempDir = createTempDirectory("dup_match_test").toFile()
        try {
            val videoFile = File(tempDir, "song.mp4").apply { writeBytes(ByteArray(1024)) }
            val existing = com.example.data.model.MediaItemEntity(
                id = "local_99aa11bb",
                title = "Midnight City__yt_dQw4w9WgXcQ",
                channelName = "Device OfflineVideoTube",
                sourceUrl = "content://media/external/video/1",
                platformName = "Device Video",
                localVideoPath = videoFile.absolutePath,
                downloadStatus = com.example.data.model.DownloadStatus.COMPLETED
            )
            val clipByYtId = YouTubeFeedClip(
                id = "yt_dQw4w9WgXcQ",
                title = "Different Title",
                channelName = "M83",
                sourceUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                youtubeVideoId = "dQw4w9WgXcQ"
            )
            assertEquals(
                existing.id,
                com.example.data.media.findExistingOfflineMatchForClip(clipByYtId, listOf(existing))?.id
            )

            val clipByCleanTitle = YouTubeFeedClip(
                id = "yt_other123456",
                title = "Midnight City (Official Video)",
                channelName = "M83",
                sourceUrl = "https://music.youtube.com/watch?v=other123456",
                youtubeVideoId = "other123456"
            )
            assertEquals(
                existing.id,
                com.example.data.media.findExistingOfflineMatchForClip(clipByCleanTitle, listOf(existing))?.id
            )
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun findLibraryCleanupCandidates_detectsRestoredDuplicateWithEmbeddedIdAndKeepsOriginal() {
        val tempDir = createTempDirectory("cleanup_dup_test").toFile()
        try {
            val f1 = File(tempDir, "orig.mp4").apply { writeBytes(ByteArray(1024)) }
            val f2 = File(tempDir, "dup.mp4").apply { writeBytes(ByteArray(1024)) }
            val original = com.example.data.model.MediaItemEntity(
                id = "yt_dQw4w9WgXcQ",
                title = "Midnight City",
                channelName = "M83",
                sourceUrl = "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
                youtubeVideoId = "dQw4w9WgXcQ",
                thumbnailUrl = "https://i.ytimg.com/vi/dQw4w9WgXcQ/hqdefault.jpg",
                localVideoPath = f1.absolutePath,
                downloadedBytes = 1024L
            )
            val restoredDup = com.example.data.model.MediaItemEntity(
                id = "local_abcd1234",
                title = "Midnight City__yt_dQw4w9WgXcQ",
                channelName = "Device OfflineVideoTube",
                sourceUrl = "content://media/external/video/2",
                thumbnailUrl = null,
                localVideoPath = f2.absolutePath,
                downloadedBytes = 1024L
            )
            val candidates = com.example.data.media.findLibraryCleanupCandidates(
                allMedia = listOf(restoredDup, original),
                fileValidator = { file, _, _ -> file != null && file.exists() }
            )
            assertEquals(1, candidates.size)
            assertEquals(com.example.data.media.CleanupCandidateKind.DUPLICATE_ENTRY, candidates[0].kind)
            assertEquals("local_abcd1234", candidates[0].mediaId)
            assertEquals("Midnight City", candidates[0].keptTitle)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}
