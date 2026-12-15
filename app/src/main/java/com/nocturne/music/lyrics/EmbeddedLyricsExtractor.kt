package com.nocturne.music.lyrics

import android.content.Context
import android.net.Uri
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.charset.Charset
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Extracts embedded lyrics directly from local audio containers:
 * - ID3v2 (MP3): USLT (unsynchronized/LRC text in frame) and TXXX (LYRICS)
 * - Vorbis Comments (FLAC / OGG / OPUS): LYRICS= or UNSYNCEDLYRICS=
 * - MP4 / M4A: ©lyr atom
 */
@Singleton
class EmbeddedLyricsExtractor @Inject constructor(
    @ApplicationContext private val context: Context
) {
    suspend fun extractEmbeddedLyrics(filePath: String, contentUri: String): String? = withContext(Dispatchers.IO) {
        try {
            val file = if (filePath.isNotBlank()) File(filePath) else null
            val bytes: ByteArray? = when {
                file != null && file.exists() && file.canRead() -> {
                    readHeaderAndFooterWindow(file)
                }
                contentUri.isNotBlank() -> {
                    context.contentResolver.openInputStream(Uri.parse(contentUri))?.use { stream ->
                        readStreamWindow(stream, maxBytes = 512 * 1024)
                    }
                }
                else -> null
            }

            if (bytes == null || bytes.size < 16) return@withContext null

            if (bytes[0] == 'I'.code.toByte() && bytes[1] == 'D'.code.toByte() && bytes[2] == '3'.code.toByte()) {
                parseId3v2Lyrics(bytes)?.let { if (it.isNotBlank()) return@withContext it }
            }

            parseVorbisCommentLyrics(bytes)?.let { if (it.isNotBlank()) return@withContext it }

            parseMp4LyricsAtom(bytes)?.let { if (it.isNotBlank()) return@withContext it }

            null
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            null
        }
    }

    private fun readStreamWindow(input: InputStream, maxBytes: Int): ByteArray {
        val buffer = ByteArray(maxBytes)
        var total = 0
        while (total < maxBytes) {
            val read = input.read(buffer, total, maxBytes - total)
            if (read <= 0) break
            total += read
        }
        return if (total == maxBytes) buffer else buffer.copyOf(total)
    }

    private fun readHeaderAndFooterWindow(file: File): ByteArray {
        val length = file.length()
        val headSize = 512 * 1024
        val tailSize = 256 * 1024
        if (length <= headSize + tailSize) {
            return file.inputStream().use { readStreamWindow(it, length.toInt()) }
        }
        val combined = ByteArray(headSize + tailSize)
        RandomAccessFile(file, "r").use { raf ->
            raf.readFully(combined, 0, headSize)
            raf.seek(length - tailSize)
            raf.readFully(combined, headSize, tailSize)
        }
        return combined
    }

    private fun parseId3v2Lyrics(data: ByteArray): String? {
        if (data.size < 10) return null
        val version = data[3].toInt() and 0xFF
        val flags = data[5].toInt() and 0xFF
        val tagSize = synchsafeToInt(data, 6).coerceAtMost(data.size - 10)
        var pos = 10
        val limit = (10 + tagSize).coerceAtMost(data.size)

        // Skip ID3v2 extended header if present (bit 6 of flags)
        if ((flags and 0x40) != 0 && pos + 4 <= limit) {
            val extSize = if (version == 4) {
                synchsafeToInt(data, pos)
            } else {
                4 + (((data[pos].toInt() and 0xFF) shl 24) or
                    ((data[pos + 1].toInt() and 0xFF) shl 16) or
                    ((data[pos + 2].toInt() and 0xFF) shl 8) or
                    (data[pos + 3].toInt() and 0xFF))
            }
            if (extSize > 0) pos += extSize
        }

        while (pos + 10 < limit) {
            val frameId = String(data, pos, 4, Charsets.ISO_8859_1)
            if (!frameId.all { it in 'A'..'Z' || it in '0'..'9' }) break

            val frameSize = if (version == 4) {
                synchsafeToInt(data, pos + 4)
            } else {
                ((data[pos + 4].toInt() and 0xFF) shl 24) or
                    ((data[pos + 5].toInt() and 0xFF) shl 16) or
                    ((data[pos + 6].toInt() and 0xFF) shl 8) or
                    (data[pos + 7].toInt() and 0xFF)
            }
            if (frameSize <= 0 || pos + 10 + frameSize > limit) break

            val frameStart = pos + 10
            val frameEnd = frameStart + frameSize
            if (frameId == "USLT" && frameSize > 4) {
                val encoding = data[frameStart].toInt() and 0xFF
                val charset = id3Charset(encoding)
                val textStart = skipId3NullTerminatedString(data, frameStart + 4, frameEnd, encoding)
                if (textStart in (frameStart + 4) until frameEnd) {
                    val text = String(data, textStart, frameEnd - textStart, charset)
                        .trim('\u0000', '\uFEFF', ' ', '\n', '\r')
                    if (text.isNotBlank()) return text
                }
            } else if (frameId == "TXXX" && frameSize > 2) {
                val encoding = data[frameStart].toInt() and 0xFF
                val charset = id3Charset(encoding)
                val descStart = frameStart + 1
                val valueStart = skipId3NullTerminatedString(data, descStart, frameEnd, encoding)
                if (valueStart > descStart && valueStart < frameEnd) {
                    val terminatorWidth = if (encoding == 1 || encoding == 2) 2 else 1
                    val descEnd = (valueStart - terminatorWidth).coerceAtLeast(descStart)
                    val desc = String(data, descStart, descEnd - descStart, charset)
                        .trim('\u0000', '\uFEFF', ' ')
                    if (desc.equals("LYRICS", ignoreCase = true) ||
                        desc.equals("UNSYNCED LYRICS", ignoreCase = true) ||
                        desc.equals("UNSYNCEDLYRICS", ignoreCase = true)
                    ) {
                        val text = String(data, valueStart, frameEnd - valueStart, charset)
                            .trim('\u0000', '\uFEFF', ' ', '\n', '\r')
                        if (text.isNotBlank()) return text
                    }
                }
            }
            pos += 10 + frameSize
        }
        return null
    }

    private fun skipId3NullTerminatedString(
        data: ByteArray,
        start: Int,
        end: Int,
        encoding: Int
    ): Int {
        var idx = start
        if (encoding == 1 || encoding == 2) {
            while (idx + 1 < end) {
                if (data[idx] == 0.toByte() && data[idx + 1] == 0.toByte()) {
                    return idx + 2
                }
                idx += 2
            }
            return end
        }
        while (idx < end && data[idx] != 0.toByte()) {
            idx++
        }
        return if (idx < end) idx + 1 else end
    }

    private fun parseVorbisCommentLyrics(data: ByteArray): String? {
        val ascii = String(data, Charsets.ISO_8859_1)
        val keys = listOf("UNSYNCEDLYRICS=", "unsyncedlyrics=", "LYRICS=", "lyrics=")
        for (key in keys) {
            var searchFrom = 0
            while (searchFrom < ascii.length) {
                val idx = ascii.indexOf(key, startIndex = searchFrom)
                if (idx < 0) break
                searchFrom = idx + key.length
                if (idx < 4) continue

                val commentLen = (data[idx - 4].toInt() and 0xFF) or
                    ((data[idx - 3].toInt() and 0xFF) shl 8) or
                    ((data[idx - 2].toInt() and 0xFF) shl 16) or
                    ((data[idx - 1].toInt() and 0xFF) shl 24)
                val valueLen = commentLen - key.length
                val valueStart = idx + key.length
                if (valueLen in 1..128_000 && valueStart + valueLen <= data.size) {
                    val decoded = String(data, valueStart, valueLen, Charsets.UTF_8)
                        .trim('\u0000', ' ')
                    if (decoded.length >= 4) return decoded
                }
            }
        }
        return null
    }

    private fun parseMp4LyricsAtom(data: ByteArray): String? {
        for (i in 0 until data.size - 24) {
            if ((data[i].toInt() and 0xFF) == 0xA9 &&
                data[i + 1] == 'l'.code.toByte() &&
                data[i + 2] == 'y'.code.toByte() &&
                data[i + 3] == 'r'.code.toByte()
            ) {
                val dataAtomOffset = i + 8
                if (dataAtomOffset + 16 <= data.size &&
                    data[dataAtomOffset] == 'd'.code.toByte() &&
                    data[dataAtomOffset + 1] == 'a'.code.toByte() &&
                    data[dataAtomOffset + 2] == 't'.code.toByte() &&
                    data[dataAtomOffset + 3] == 'a'.code.toByte()
                ) {
                    val atomSize = ((data[i + 4].toInt() and 0xFF) shl 24) or
                        ((data[i + 5].toInt() and 0xFF) shl 16) or
                        ((data[i + 6].toInt() and 0xFF) shl 8) or
                        (data[i + 7].toInt() and 0xFF)
                    val textStart = dataAtomOffset + 12
                    val textLen = atomSize - 16
                    if (textLen in 1..128_000 && textStart + textLen <= data.size) {
                        val dataType = data[dataAtomOffset + 7].toInt() and 0xFF
                        val charset = if (dataType == 2) Charsets.UTF_16BE else Charsets.UTF_8
                        val decoded = String(data, textStart, textLen, charset).trim('\u0000', ' ')
                        if (decoded.isNotBlank()) return decoded
                    }
                }
            }
        }
        return null
    }

    private fun synchsafeToInt(bytes: ByteArray, offset: Int): Int {
        return ((bytes[offset].toInt() and 0x7F) shl 21) or
            ((bytes[offset + 1].toInt() and 0x7F) shl 14) or
            ((bytes[offset + 2].toInt() and 0x7F) shl 7) or
            (bytes[offset + 3].toInt() and 0x7F)
    }

    private fun id3Charset(encodingByte: Int): Charset = when (encodingByte) {
        0 -> Charsets.ISO_8859_1
        1 -> Charsets.UTF_16
        2 -> Charsets.UTF_16BE
        3 -> Charsets.UTF_8
        else -> Charsets.UTF_8
    }
}
