package com.example.data.media

import de.sciss.jump3r.mp3.BitStream
import de.sciss.jump3r.mp3.GainAnalysis
import de.sciss.jump3r.mp3.GetAudio
import de.sciss.jump3r.mp3.ID3Tag
import de.sciss.jump3r.mp3.Lame
import de.sciss.jump3r.mp3.LameGlobalFlags
import de.sciss.jump3r.mp3.MPEGMode
import de.sciss.jump3r.mp3.Parse
import de.sciss.jump3r.mp3.Presets
import de.sciss.jump3r.mp3.Quantize
import de.sciss.jump3r.mp3.QuantizePVT
import de.sciss.jump3r.mp3.Reservoir
import de.sciss.jump3r.mp3.Takehiro
import de.sciss.jump3r.mp3.VBRTag
import de.sciss.jump3r.mp3.VbrMode
import de.sciss.jump3r.mp3.Version
import de.sciss.jump3r.mpg.Common
import de.sciss.jump3r.mpg.Interface
import de.sciss.jump3r.mpg.MPGLib
import java.io.Closeable
import java.io.OutputStream
import kotlin.math.roundToInt

internal fun resolveTargetMp3SampleRate(inputSampleRate: Int): Int {
    return when {
        inputSampleRate <= 0 -> 44100
        inputSampleRate < 32000 -> 44100
        inputSampleRate == 32000 || inputSampleRate == 44100 || inputSampleRate == 48000 -> inputSampleRate
        inputSampleRate < 40000 -> 44100
        else -> 48000
    }
}

internal fun resolveTargetMp3Bitrate(requestedKbps: Int): Int {
    return when {
        requestedKbps >= 320 -> 320
        requestedKbps >= 256 -> 256
        requestedKbps >= 192 -> 192
        requestedKbps >= 160 -> 160
        requestedKbps >= 128 -> 128
        requestedKbps >= 96 -> 96
        else -> 320
    }
}

internal fun pcm16LeSampleToLameInt(lowByte: Byte, highByte: Byte): Int {
    return ((lowByte.toInt() and 0xFF) shl 16) or ((highByte.toInt() and 0xFF) shl 24)
}

internal fun pcmFloatToLameInt(sample: Float): Int {
    val clamped = if (sample.isNaN()) 0f else sample.coerceIn(-1.0f, 1.0f)
    return (clamped * 2147483647.0f).roundToInt()
}

/**
 * Pure-Java LAME MP3 encoder (powered by jump3r) with no javax.sound dependencies,
 * safe for Android ART and configured for highest-quality CBR MP3 (320 kbps default, LAME -q 2).
 */
class Mp3LameEncoder(
    inputSampleRate: Int,
    inputChannels: Int,
    requestedBitrateKbps: Int = 320,
    qualityLevel: Int = QUALITY_HIGH,
    title: String? = null,
    artist: String? = null
) : Closeable {

    companion object {
        const val QUALITY_HIGHEST = 1
        const val QUALITY_HIGH = 2
    }

    val sampleRateIn: Int = inputSampleRate.coerceAtLeast(8000)
    val channelsIn: Int = inputChannels.coerceAtLeast(1)
    val encodedChannels: Int = if (channelsIn == 1) 1 else 2
    val sampleRateOut: Int = resolveTargetMp3SampleRate(sampleRateIn)
    val bitrateKbps: Int = resolveTargetMp3Bitrate(requestedBitrateKbps)

    private val lame: Lame
    private val gfp: LameGlobalFlags
    private var closed = false
    private var mp3Buffer = ByteArray(16384)
    private var leftScratch = IntArray(4096)
    private var rightScratch = IntArray(4096)

    init {
        val ga = GainAnalysis()
        val bs = BitStream()
        val p = Presets()
        val qupvt = QuantizePVT()
        val qu = Quantize()
        val vbr = VBRTag()
        val ver = Version()
        val id3 = ID3Tag()
        val rv = Reservoir()
        val tak = Takehiro()
        val parse = Parse()
        val mpg = MPGLib()
        val intf = Interface()
        val common = Common()
        val gaud = GetAudio()

        lame = Lame()
        lame.setModules(ga, bs, p, qupvt, qu, vbr, ver, id3, mpg)
        bs.setModules(ga, mpg, ver, vbr)
        id3.setModules(bs, ver)
        p.setModules(lame)
        qu.setModules(bs, rv, qupvt, tak)
        qupvt.setModules(tak, rv, lame.enc.psy)
        rv.setModules(bs)
        tak.setModules(qupvt)
        vbr.setModules(lame, bs, ver)
        gaud.setModules(parse, mpg)
        parse.setModules(ver, id3, p)
        mpg.setModules(intf, common)
        intf.setModules(vbr, common)

        gfp = lame.lame_init()
        gfp.num_channels = encodedChannels
        gfp.in_samplerate = sampleRateIn
        gfp.out_samplerate = sampleRateOut
        gfp.mode = if (encodedChannels == 1) MPEGMode.MONO else MPEGMode.JOINT_STEREO
        gfp.VBR = VbrMode.vbr_off
        gfp.brate = bitrateKbps
        gfp.quality = qualityLevel.coerceIn(0, 9)
        gfp.bWriteVbrTag = false
        gfp.findReplayGain = false

        id3.id3tag_init(gfp)
        val cleanTitle = title?.trim()?.take(120)?.takeIf { it.isNotEmpty() }
        val cleanArtist = artist?.trim()?.take(120)?.takeIf { it.isNotEmpty() }
        if (cleanTitle != null || cleanArtist != null) {
            id3.id3tag_add_v2(gfp)
            if (cleanTitle != null) {
                runCatching { id3.id3tag_set_title(gfp, cleanTitle) }
            }
            if (cleanArtist != null) {
                runCatching { id3.id3tag_set_artist(gfp, cleanArtist) }
            }
            gfp.write_id3tag_automatic = true
        } else {
            gfp.write_id3tag_automatic = false
        }

        val rc = lame.lame_init_params(gfp)
        require(rc >= 0) { "Failed to initialize MP3 LAME encoder (code=$rc)" }
    }

    /**
     * Encodes little-endian signed 16-bit interleaved PCM bytes and writes MP3 frames to [output].
     */
    fun encodePcm16Le(pcmBytes: ByteArray, lengthBytes: Int, output: OutputStream): Int {
        check(!closed) { "Encoder already closed" }
        val bytesPerFrame = channelsIn * 2
        val frameCount = lengthBytes / bytesPerFrame
        if (frameCount <= 0) return 0

        ensureScratchCapacity(frameCount)
        if (channelsIn == 1) {
            var byteIdx = 0
            for (i in 0 until frameCount) {
                val sample = pcm16LeSampleToLameInt(pcmBytes[byteIdx], pcmBytes[byteIdx + 1])
                leftScratch[i] = sample
                rightScratch[i] = sample
                byteIdx += 2
            }
        } else {
            var byteIdx = 0
            for (i in 0 until frameCount) {
                leftScratch[i] = pcm16LeSampleToLameInt(pcmBytes[byteIdx], pcmBytes[byteIdx + 1])
                rightScratch[i] = pcm16LeSampleToLameInt(pcmBytes[byteIdx + 2], pcmBytes[byteIdx + 3])
                byteIdx += bytesPerFrame
            }
        }
        return encodeIntSamples(frameCount, output)
    }

    /**
     * Encodes little-endian 32-bit IEEE float interleaved PCM bytes and writes MP3 frames to [output].
     */
    fun encodePcmFloatLe(pcmBytes: ByteArray, lengthBytes: Int, output: OutputStream): Int {
        check(!closed) { "Encoder already closed" }
        val bytesPerFrame = channelsIn * 4
        val frameCount = lengthBytes / bytesPerFrame
        if (frameCount <= 0) return 0

        ensureScratchCapacity(frameCount)
        var byteIdx = 0
        for (i in 0 until frameCount) {
            val lBits = readInt32Le(pcmBytes, byteIdx)
            val lSample = pcmFloatToLameInt(Float.fromBits(lBits))
            leftScratch[i] = lSample
            if (channelsIn == 1) {
                rightScratch[i] = lSample
            } else {
                val rBits = readInt32Le(pcmBytes, byteIdx + 4)
                rightScratch[i] = pcmFloatToLameInt(Float.fromBits(rBits))
            }
            byteIdx += bytesPerFrame
        }
        return encodeIntSamples(frameCount, output)
    }

    /**
     * Encodes little-endian signed 32-bit integer interleaved PCM bytes and writes MP3 frames to [output].
     */
    fun encodePcm32Le(pcmBytes: ByteArray, lengthBytes: Int, output: OutputStream): Int {
        check(!closed) { "Encoder already closed" }
        val bytesPerFrame = channelsIn * 4
        val frameCount = lengthBytes / bytesPerFrame
        if (frameCount <= 0) return 0

        ensureScratchCapacity(frameCount)
        var byteIdx = 0
        for (i in 0 until frameCount) {
            val lSample = readInt32Le(pcmBytes, byteIdx)
            leftScratch[i] = lSample
            rightScratch[i] = if (channelsIn == 1) lSample else readInt32Le(pcmBytes, byteIdx + 4)
            byteIdx += bytesPerFrame
        }
        return encodeIntSamples(frameCount, output)
    }

    /**
     * Encodes unsigned 8-bit interleaved PCM bytes and writes MP3 frames to [output].
     */
    fun encodePcm8Bit(pcmBytes: ByteArray, lengthBytes: Int, output: OutputStream): Int {
        check(!closed) { "Encoder already closed" }
        val frameCount = lengthBytes / channelsIn
        if (frameCount <= 0) return 0

        ensureScratchCapacity(frameCount)
        var byteIdx = 0
        for (i in 0 until frameCount) {
            val lSample = ((pcmBytes[byteIdx].toInt() and 0xFF) - 128) shl 24
            leftScratch[i] = lSample
            rightScratch[i] = if (channelsIn == 1) {
                lSample
            } else {
                ((pcmBytes[byteIdx + 1].toInt() and 0xFF) - 128) shl 24
            }
            byteIdx += channelsIn
        }
        return encodeIntSamples(frameCount, output)
    }

    fun finish(output: OutputStream): Int {
        if (closed) return 0
        val required = maxOf(16384, mp3Buffer.size)
        if (mp3Buffer.size < required) {
            mp3Buffer = ByteArray(required)
        }
        val flushed = lame.lame_encode_flush(gfp, mp3Buffer, 0, mp3Buffer.size)
        if (flushed > 0) {
            output.write(mp3Buffer, 0, flushed)
            return flushed
        }
        return 0
    }

    override fun close() {
        if (!closed) {
            closed = true
            runCatching { lame.lame_close(gfp) }
        }
    }

    private fun encodeIntSamples(sampleFrames: Int, output: OutputStream): Int {
        val neededOut = maxOf(16384, (sampleFrames * 5) / 4 + 8192)
        if (mp3Buffer.size < neededOut) {
            mp3Buffer = ByteArray(neededOut)
        }
        val encoded = lame.lame_encode_buffer_int(
            gfp,
            leftScratch,
            rightScratch,
            sampleFrames,
            mp3Buffer,
            0,
            mp3Buffer.size
        )
        check(encoded >= 0) { "LAME MP3 encoding error (code=$encoded)" }
        if (encoded > 0) {
            output.write(mp3Buffer, 0, encoded)
        }
        return encoded
    }

    private fun ensureScratchCapacity(sampleFrames: Int) {
        if (leftScratch.size < sampleFrames) {
            leftScratch = IntArray(sampleFrames)
            rightScratch = IntArray(sampleFrames)
        }
    }

    private fun readInt32Le(bytes: ByteArray, offset: Int): Int {
        return (bytes[offset].toInt() and 0xFF) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 8) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 3].toInt() and 0xFF) shl 24)
    }
}
