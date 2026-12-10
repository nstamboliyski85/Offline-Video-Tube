package com.example.data.media

import android.media.MediaMetadataRetriever
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.charset.Charset

data class Mp3Id3Tags(
    val title: String = "",
    val artist: String = "",
    val album: String = ""
)

object Mp3Id3TagHelper {

    fun decodeSynchsafeInt(b0: Byte, b1: Byte, b2: Byte, b3: Byte): Int {
        return ((b0.toInt() and 0x7F) shl 21) or
            ((b1.toInt() and 0x7F) shl 14) or
            ((b2.toInt() and 0x7F) shl 7) or
            (b3.toInt() and 0x7F)
    }

    fun encodeSynchsafeInt(value: Int): ByteArray {
        val v = value.coerceAtLeast(0)
        return byteArrayOf(
            ((v ushr 21) and 0x7F).toByte(),
            ((v ushr 14) and 0x7F).toByte(),
            ((v ushr 7) and 0x7F).toByte(),
            (v and 0x7F).toByte()
        )
    }

    private fun encodeBigEndianInt(value: Int): ByteArray {
        return byteArrayOf(
            ((value ushr 24) and 0xFF).toByte(),
            ((value ushr 16) and 0xFF).toByte(),
            ((value ushr 8) and 0xFF).toByte(),
            (value and 0xFF).toByte()
        )
    }

    private fun decodeBigEndianInt(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0xFF) shl 24) or
            ((bytes[offset + 1].toInt() and 0xFF) shl 16) or
            ((bytes[offset + 2].toInt() and 0xFF) shl 8) or
            (bytes[offset + 3].toInt() and 0xFF)
    }

    private fun decodeId3TextPayload(payload: ByteArray): String {
        if (payload.isEmpty()) return ""
        val encodingByte = payload[0].toInt() and 0xFF
        val textBytes = if (encodingByte in 0..3) {
            payload.copyOfRange(1, payload.size)
        } else {
            // Unexpected missing encoding byte; treat full payload as ISO-8859-1
            return String(payload, Charsets.ISO_8859_1).trim('\u0000', ' ')
        }
        val decoded = when (encodingByte) {
            0 -> String(textBytes, Charsets.ISO_8859_1)
            1 -> {
                if (textBytes.size >= 2 && textBytes[0] == 0xFF.toByte() && textBytes[1] == 0xFE.toByte()) {
                    String(textBytes, 2, textBytes.size - 2, Charsets.UTF_16LE)
                } else if (textBytes.size >= 2 && textBytes[0] == 0xFE.toByte() && textBytes[1] == 0xFF.toByte()) {
                    String(textBytes, 2, textBytes.size - 2, Charsets.UTF_16BE)
                } else {
                    String(textBytes, Charsets.UTF_16)
                }
            }
            2 -> String(textBytes, Charsets.UTF_16BE)
            3 -> String(textBytes, Charsets.UTF_8)
            else -> String(textBytes, Charsets.ISO_8859_1)
        }
        return decoded.substringBefore('\u0000').trim()
    }

    fun computeId3v2TotalTagBytes(header10: ByteArray, totalFileLength: Long): Long {
        if (header10.size < 10) return 0L
        if (header10[0] != 'I'.code.toByte() ||
            header10[1] != 'D'.code.toByte() ||
            header10[2] != '3'.code.toByte()
        ) {
            return 0L
        }
        val majorVersion = header10[3].toInt() and 0xFF
        val flags = header10[5].toInt() and 0xFF
        val tagBodySize = decodeSynchsafeInt(header10[6], header10[7], header10[8], header10[9])
        val footerSize = if (majorVersion >= 4 && (flags and 0x10) != 0) 10 else 0
        val total = 10L + tagBodySize.toLong() + footerSize.toLong()
        return total.coerceIn(0L, totalFileLength)
    }

    fun parseId3v2FromHeaderBytes(tagBytes: ByteArray): Mp3Id3Tags {
        if (tagBytes.size < 10 ||
            tagBytes[0] != 'I'.code.toByte() ||
            tagBytes[1] != 'D'.code.toByte() ||
            tagBytes[2] != '3'.code.toByte()
        ) {
            return Mp3Id3Tags()
        }
        val majorVersion = tagBytes[3].toInt() and 0xFF
        val flags = tagBytes[5].toInt() and 0xFF
        val tagBodySize = decodeSynchsafeInt(tagBytes[6], tagBytes[7], tagBytes[8], tagBytes[9])
        val limit = minOf(tagBytes.size, 10 + tagBodySize)

        var pos = 10
        // Skip ID3v2.3/2.4 extended header if present (bit 6 = 0x40)
        if (majorVersion >= 3 && (flags and 0x40) != 0 && pos + 4 <= limit) {
            val extSize = if (majorVersion == 4) {
                decodeSynchsafeInt(tagBytes[pos], tagBytes[pos + 1], tagBytes[pos + 2], tagBytes[pos + 3])
            } else {
                4 + decodeBigEndianInt(tagBytes, pos)
            }
            if (extSize > 0) pos += extSize
        }

        var title = ""
        var artist = ""
        var album = ""

        if (majorVersion == 2) {
            while (pos + 6 <= limit) {
                if (tagBytes[pos] == 0.toByte()) break
                val frameId = String(tagBytes, pos, 3, Charsets.ISO_8859_1)
                val frameSize = ((tagBytes[pos + 3].toInt() and 0xFF) shl 16) or
                    ((tagBytes[pos + 4].toInt() and 0xFF) shl 8) or
                    (tagBytes[pos + 5].toInt() and 0xFF)
                pos += 6
                if (frameSize <= 0 || pos + frameSize > limit) break
                val payload = tagBytes.copyOfRange(pos, pos + frameSize)
                when (frameId) {
                    "TT2" -> if (title.isBlank()) title = decodeId3TextPayload(payload)
                    "TP1" -> if (artist.isBlank()) artist = decodeId3TextPayload(payload)
                    "TAL" -> if (album.isBlank()) album = decodeId3TextPayload(payload)
                }
                pos += frameSize
            }
        } else if (majorVersion in 3..4) {
            while (pos + 10 <= limit) {
                if (tagBytes[pos] == 0.toByte()) break
                val frameId = String(tagBytes, pos, 4, Charsets.ISO_8859_1)
                val frameSize = if (majorVersion == 4) {
                    decodeSynchsafeInt(tagBytes[pos + 4], tagBytes[pos + 5], tagBytes[pos + 6], tagBytes[pos + 7])
                } else {
                    decodeBigEndianInt(tagBytes, pos + 4)
                }
                pos += 10
                if (frameSize <= 0 || pos + frameSize > limit) break
                val payload = tagBytes.copyOfRange(pos, pos + frameSize)
                when (frameId) {
                    "TIT2" -> if (title.isBlank()) title = decodeId3TextPayload(payload)
                    "TPE1" -> if (artist.isBlank()) artist = decodeId3TextPayload(payload)
                    "TALB" -> if (album.isBlank()) album = decodeId3TextPayload(payload)
                }
                pos += frameSize
            }
        }

        return Mp3Id3Tags(title = title, artist = artist, album = album)
    }

    fun parseId3v1FromTailBytes(tail128: ByteArray): Mp3Id3Tags {
        if (tail128.size < 128) return Mp3Id3Tags()
        if (tail128[0] != 'T'.code.toByte() ||
            tail128[1] != 'A'.code.toByte() ||
            tail128[2] != 'G'.code.toByte()
        ) {
            return Mp3Id3Tags()
        }
        fun readField(start: Int, length: Int): String {
            return String(tail128, start, length, Charset.forName("ISO-8859-1"))
                .substringBefore('\u0000')
                .trim()
        }
        return Mp3Id3Tags(
            title = readField(3, 30),
            artist = readField(33, 30),
            album = readField(63, 30)
        )
    }

    fun readMp3Id3TagsFromBytes(bytes: ByteArray): Mp3Id3Tags {
        val v2 = parseId3v2FromHeaderBytes(bytes)
        val v1 = if (bytes.size >= 128) {
            parseId3v1FromTailBytes(bytes.copyOfRange(bytes.size - 128, bytes.size))
        } else {
            Mp3Id3Tags()
        }
        return Mp3Id3Tags(
            title = v2.title.ifBlank { v1.title },
            artist = v2.artist.ifBlank { v1.artist },
            album = v2.album.ifBlank { v1.album }
        )
    }

    private fun buildId3v23TextFrame(frameId: String, value: String): ByteArray? {
        val clean = value.trim().take(200)
        if (clean.isEmpty()) return null
        val textBytes = clean.toByteArray(Charsets.UTF_16LE)
        val payloadSize = 1 + 2 + textBytes.size // encoding (0x01) + BOM (0xFF 0xFE) + UTF-16LE
        val out = ByteArrayOutputStream(10 + payloadSize)
        out.write(frameId.toByteArray(Charsets.ISO_8859_1), 0, 4)
        out.write(encodeBigEndianInt(payloadSize))
        out.write(0) // flags byte 1
        out.write(0) // flags byte 2
        out.write(0x01) // UTF-16 with BOM
        out.write(0xFF)
        out.write(0xFE)
        out.write(textBytes)
        return out.toByteArray()
    }

    fun buildId3v23TagBytes(
        title: String,
        artist: String,
        album: String = "Offline Video Tube"
    ): ByteArray {
        val frames = listOfNotNull(
            buildId3v23TextFrame("TIT2", title),
            buildId3v23TextFrame("TPE1", artist),
            buildId3v23TextFrame("TALB", album)
        )
        if (frames.isEmpty()) return ByteArray(0)
        val bodySize = frames.sumOf { it.size }
        val out = ByteArrayOutputStream(10 + bodySize)
        out.write('I'.code)
        out.write('D'.code)
        out.write('3'.code)
        out.write(3) // ID3v2.3
        out.write(0) // revision 0
        out.write(0) // flags 0
        out.write(encodeSynchsafeInt(bodySize))
        frames.forEach { out.write(it) }
        return out.toByteArray()
    }

    fun buildId3v1TagBytes(
        title: String,
        artist: String,
        album: String = "Offline Video Tube"
    ): ByteArray {
        val block = ByteArray(128)
        block[0] = 'T'.code.toByte()
        block[1] = 'A'.code.toByte()
        block[2] = 'G'.code.toByte()

        fun writeFixed(text: String, offset: Int, maxLen: Int) {
            val raw = text.trim().toByteArray(Charsets.ISO_8859_1)
            val copyLen = minOf(raw.size, maxLen)
            System.arraycopy(raw, 0, block, offset, copyLen)
        }

        writeFixed(title, 3, 30)
        writeFixed(artist, 33, 30)
        writeFixed(album, 63, 30)
        block[127] = 0xFF.toByte() // Unknown genre
        return block
    }

    fun patchMp3BytesWithId3Tags(
        mp3Bytes: ByteArray,
        title: String,
        artist: String,
        album: String = "Offline Video Tube"
    ): ByteArray {
        val audioStart = if (mp3Bytes.size >= 10) {
            computeId3v2TotalTagBytes(mp3Bytes.copyOfRange(0, 10), mp3Bytes.size.toLong()).toInt()
        } else 0
        val hasId3v1Tail = mp3Bytes.size - audioStart >= 128 &&
            mp3Bytes[mp3Bytes.size - 128] == 'T'.code.toByte() &&
            mp3Bytes[mp3Bytes.size - 127] == 'A'.code.toByte() &&
            mp3Bytes[mp3Bytes.size - 126] == 'G'.code.toByte()
        val audioEnd = if (hasId3v1Tail) mp3Bytes.size - 128 else mp3Bytes.size

        val v2 = buildId3v23TagBytes(title, artist, album)
        val v1 = buildId3v1TagBytes(title, artist, album)
        val audioLength = (audioEnd - audioStart).coerceAtLeast(0)
        val out = ByteArrayOutputStream(v2.size + audioLength + v1.size)
        out.write(v2)
        if (audioLength > 0) {
            out.write(mp3Bytes, audioStart, audioLength)
        }
        out.write(v1)
        return out.toByteArray()
    }

    suspend fun readMp3Id3Tags(filePath: String): Mp3Id3Tags = withContext(Dispatchers.IO) {
        val file = File(filePath)
        if (!file.exists() || file.length() == 0L) return@withContext Mp3Id3Tags()

        var v2Tags = Mp3Id3Tags()
        var v1Tags = Mp3Id3Tags()

        runCatching {
            RandomAccessFile(file, "r").use { raf ->
                val fileLen = raf.length()
                if (fileLen >= 10L) {
                    val header = ByteArray(10)
                    raf.seek(0L)
                    raf.readFully(header)
                    val totalV2 = computeId3v2TotalTagBytes(header, fileLen)
                    if (totalV2 >= 10L) {
                        val readLen = minOf(totalV2, 512L * 1024L).toInt()
                        val v2Buf = ByteArray(readLen)
                        raf.seek(0L)
                        raf.readFully(v2Buf)
                        v2Tags = parseId3v2FromHeaderBytes(v2Buf)
                    }
                }
                if (fileLen >= 128L) {
                    val tail = ByteArray(128)
                    raf.seek(fileLen - 128L)
                    raf.readFully(tail)
                    v1Tags = parseId3v1FromTailBytes(tail)
                }
            }
        }

        var title = v2Tags.title.ifBlank { v1Tags.title }
        var artist = v2Tags.artist.ifBlank { v1Tags.artist }
        var album = v2Tags.album.ifBlank { v1Tags.album }

        if (title.isBlank() || artist.isBlank()) {
            val retriever = MediaMetadataRetriever()
            runCatching {
                retriever.setDataSource(file.absolutePath)
                if (title.isBlank()) {
                    title = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE).orEmpty().trim()
                }
                if (artist.isBlank()) {
                    artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST).orEmpty().trim()
                }
                if (album.isBlank()) {
                    album = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ALBUM).orEmpty().trim()
                }
            }
            runCatching { retriever.release() }
        }

        Mp3Id3Tags(title = title, artist = artist, album = album)
    }

    suspend fun writeMp3Id3Tags(
        filePath: String,
        title: String,
        artist: String,
        album: String = "Offline Video Tube"
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val file = File(filePath)
            require(file.exists() && file.length() > 0L) { "MP3 file not found on device" }
            require(file.extension.equals("mp3", ignoreCase = true)) { "ID3 tag editing is supported for MP3 files" }

            val fileLen = file.length()
            var audioStart = 0L
            var audioEnd = fileLen

            RandomAccessFile(file, "r").use { raf ->
                if (fileLen >= 10L) {
                    val header = ByteArray(10)
                    raf.seek(0L)
                    raf.readFully(header)
                    audioStart = computeId3v2TotalTagBytes(header, fileLen)
                }
                if (fileLen - audioStart >= 128L) {
                    val tail = ByteArray(3)
                    raf.seek(fileLen - 128L)
                    raf.readFully(tail)
                    if (tail[0] == 'T'.code.toByte() &&
                        tail[1] == 'A'.code.toByte() &&
                        tail[2] == 'G'.code.toByte()
                    ) {
                        audioEnd = fileLen - 128L
                    }
                }
            }

            val v2Bytes = buildId3v23TagBytes(title, artist, album)
            val v1Bytes = buildId3v1TagBytes(title, artist, album)
            val parentDir = file.parentFile ?: error("Invalid MP3 parent folder")
            val tempFile = File(parentDir, "${file.name}.id3tmp")
            if (tempFile.exists()) tempFile.delete()

            try {
                BufferedOutputStream(FileOutputStream(tempFile), 64 * 1024).use { out ->
                    if (v2Bytes.isNotEmpty()) {
                        out.write(v2Bytes)
                    }
                    var remaining = (audioEnd - audioStart).coerceAtLeast(0L)
                    if (remaining > 0L) {
                        FileInputStream(file).use { input ->
                            var skipped = 0L
                            while (skipped < audioStart) {
                                val s = input.skip(audioStart - skipped)
                                if (s <= 0L) {
                                    if (input.read() < 0) break else skipped += 1L
                                } else {
                                    skipped += s
                                }
                            }
                            val buf = ByteArray(64 * 1024)
                            while (remaining > 0L) {
                                val toRead = minOf(buf.size.toLong(), remaining).toInt()
                                val read = input.read(buf, 0, toRead)
                                if (read <= 0) break
                                out.write(buf, 0, read)
                                remaining -= read
                            }
                        }
                    }
                    out.write(v1Bytes)
                    out.flush()
                }
                require(tempFile.exists() && tempFile.length() > v1Bytes.size) {
                    "Failed to write updated MP3 tags"
                }
                if (!tempFile.renameTo(file)) {
                    tempFile.copyTo(file, overwrite = true)
                    tempFile.delete()
                }
            } catch (e: Exception) {
                if (tempFile.exists()) tempFile.delete()
                throw e
            }
            Unit
        }
    }
}
