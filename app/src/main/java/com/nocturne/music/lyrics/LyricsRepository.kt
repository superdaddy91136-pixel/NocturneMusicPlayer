package com.nocturne.music.lyrics

import android.content.Context
import android.net.Uri
import android.os.Environment
import com.nocturne.music.database.LyricsCacheEntity
import com.nocturne.music.database.MusicDao
import com.nocturne.music.datastore.UserPreferencesRepository
import com.nocturne.music.model.LyricsDocument
import com.nocturne.music.model.LyricsSource
import com.nocturne.music.model.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.BufferedReader
import java.io.File
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LyricsRepository @Inject constructor(
    @ApplicationContext private val context: Context,
    private val musicDao: MusicDao,
    private val embeddedLyricsExtractor: EmbeddedLyricsExtractor,
    private val preferencesRepository: UserPreferencesRepository
) {
    val cachedLyricsCountFlow: Flow<Int> = musicDao.observeCachedLyricsCount()

    suspend fun loadLyricsForSong(
        song: Song,
        forceRefresh: Boolean = false
    ): LyricsDocument = withContext(Dispatchers.IO) {
        val settings = preferencesRepository.userSettingsFlow.first()
        val existingCached = musicDao.getCachedLyrics(song.id)
        val preservedUserOffsetMs = existingCached?.offsetMs ?: 0L

        if (!forceRefresh && existingCached != null && existingCached.rawContent.isNotBlank()) {
            val source = runCatching { LyricsSource.valueOf(existingCached.sourceName) }
                .getOrDefault(LyricsSource.LOCAL_LRC)
            val isStaleLocalPreference =
                (settings.preferEmbeddedLyrics && source == LyricsSource.LOCAL_LRC) ||
                    (!settings.preferEmbeddedLyrics && source == LyricsSource.EMBEDDED)
            if (!isStaleLocalPreference) {
                return@withContext LrcParser.parse(
                    songId = song.id,
                    rawText = existingCached.rawContent,
                    source = source,
                    customOffsetMs = existingCached.offsetMs,
                    lrcFilePath = existingCached.lrcFilePath
                )
            }
        }

        val discoveryOrder = if (settings.preferEmbeddedLyrics) {
            listOf("EMBEDDED", "LOCAL_LRC")
        } else {
            listOf("LOCAL_LRC", "EMBEDDED")
        }

        for (step in discoveryOrder) {
            when (step) {
                "LOCAL_LRC" -> {
                    val localFile = findLocalLrcFile(song)
                    if (localFile != null && localFile.exists() && localFile.canRead()) {
                        val content = runCatching { localFile.readText(Charsets.UTF_8) }.getOrNull()
                        if (!content.isNullOrBlank()) {
                            return@withContext cacheAndParse(
                                songId = song.id,
                                rawContent = content,
                                source = LyricsSource.LOCAL_LRC,
                                lrcFilePath = localFile.absolutePath,
                                userOffsetMs = preservedUserOffsetMs
                            )
                        }
                    }
                }
                "EMBEDDED" -> {
                    val embedded = embeddedLyricsExtractor.extractEmbeddedLyrics(
                        filePath = song.filePath,
                        contentUri = song.contentUri
                    )
                    if (!embedded.isNullOrBlank()) {
                        return@withContext cacheAndParse(
                            songId = song.id,
                            rawContent = embedded,
                            source = LyricsSource.EMBEDDED,
                            lrcFilePath = null,
                            userOffsetMs = preservedUserOffsetMs
                        )
                    }
                }
            }
        }

        // Fall back to existing cache if preference changed but preferred source doesn't exist
        if (!forceRefresh && existingCached != null && existingCached.rawContent.isNotBlank()) {
            val source = runCatching { LyricsSource.valueOf(existingCached.sourceName) }
                .getOrDefault(LyricsSource.LOCAL_LRC)
            return@withContext LrcParser.parse(
                songId = song.id,
                rawText = existingCached.rawContent,
                source = source,
                customOffsetMs = existingCached.offsetMs,
                lrcFilePath = existingCached.lrcFilePath
            )
        }

        if (settings.autoFetchOnlineLyrics) {
            val onlineDoc = fetchOnlineLyricsAndCache(song)
            if (onlineDoc.source != LyricsSource.NONE) {
                return@withContext onlineDoc
            }
        }

        LyricsDocument(
            songId = song.id,
            isSynced = false,
            hasWordSync = false,
            source = LyricsSource.NONE
        )
    }

    suspend fun importLrcFromUri(songId: Long, documentUri: Uri): LyricsDocument = withContext(Dispatchers.IO) {
        val rawContent = try {
            context.contentResolver.openInputStream(documentUri)?.use { stream ->
                val maxChars = 512 * 1024
                val reader = BufferedReader(InputStreamReader(stream, Charsets.UTF_8))
                val buf = CharArray(8192)
                val sb = StringBuilder()
                while (sb.length < maxChars) {
                    val read = reader.read(buf, 0, minOf(buf.size, maxChars - sb.length))
                    if (read <= 0) break
                    sb.append(buf, 0, read)
                }
                sb.toString()
            }.orEmpty()
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            ""
        }

        if (rawContent.isBlank()) {
            return@withContext LyricsDocument(
                songId = songId,
                isSynced = false,
                hasWordSync = false,
                source = LyricsSource.NONE
            )
        }

        cacheAndParse(
            songId = songId,
            rawContent = rawContent,
            source = LyricsSource.IMPORTED_LRC,
            lrcFilePath = documentUri.toString(),
            userOffsetMs = 0L
        )
    }

    suspend fun saveManualLyricsText(songId: Long, rawLrcOrText: String): LyricsDocument = withContext(Dispatchers.IO) {
        if (rawLrcOrText.isBlank()) {
            musicDao.deleteLyricsForSong(songId)
            return@withContext LyricsDocument(
                songId = songId,
                isSynced = false,
                hasWordSync = false,
                source = LyricsSource.NONE
            )
        }
        cacheAndParse(
            songId = songId,
            rawContent = rawLrcOrText,
            source = LyricsSource.IMPORTED_LRC,
            lrcFilePath = null,
            userOffsetMs = 0L
        )
    }

    suspend fun fetchOnlineLyricsAndCache(song: Song): LyricsDocument = withContext(Dispatchers.IO) {
        try {
            val cleanArtist = song.artist.takeUnless { it.equals("Unknown Artist", true) || it == "<unknown>" }.orEmpty()
            val cleanAlbum = song.album.takeUnless { it.equals("Unknown Album", true) || it == "<unknown>" }.orEmpty()
            val trackEncoded = URLEncoder.encode(song.title, "UTF-8")
            val artistEncoded = URLEncoder.encode(cleanArtist, "UTF-8")
            val albumEncoded = URLEncoder.encode(cleanAlbum, "UTF-8")
            val durationSec = (song.durationMs / 1000L).coerceAtLeast(1L)
            val urlString = "https://lrclib.net/api/get?track_name=$trackEncoded&artist_name=$artistEncoded&album_name=$albumEncoded&duration=$durationSec"

            val connection = (URL(urlString).openConnection() as HttpURLConnection).apply {
                requestMethod = "GET"
                connectTimeout = 5000
                readTimeout = 5000
                setRequestProperty("User-Agent", "NocturneMusicPlayer/1.0 (Android; Offline-First Audio Player)")
            }

            try {
                if (connection.responseCode == HttpURLConnection.HTTP_OK) {
                    val responseBody = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    val json = JSONObject(responseBody)
                    val syncedLyrics = if (json.isNull("syncedLyrics")) "" else json.optString("syncedLyrics", "").trim()
                    val plainLyrics = if (json.isNull("plainLyrics")) "" else json.optString("plainLyrics", "").trim()
                    val bestLyrics = syncedLyrics.ifBlank { plainLyrics }
                    if (bestLyrics.isNotBlank()) {
                        return@withContext cacheAndParse(
                            songId = song.id,
                            rawContent = bestLyrics,
                            source = LyricsSource.ONLINE_CACHE,
                            lrcFilePath = null,
                            userOffsetMs = 0L
                        )
                    }
                }
            } finally {
                connection.disconnect()
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Throwable) {
            // Device is offline or API unreachable; fail silently as an offline-first player
        }

        LyricsDocument(
            songId = song.id,
            isSynced = false,
            hasWordSync = false,
            source = LyricsSource.NONE
        )
    }

    suspend fun adjustLyricsOffset(songId: Long, deltaMs: Long): LyricsDocument? = withContext(Dispatchers.IO) {
        val cached = musicDao.getCachedLyrics(songId) ?: return@withContext null
        val newOffset = (cached.offsetMs + deltaMs).coerceIn(-15_000L, 15_000L)
        musicDao.updateLyricsOffset(songId, newOffset)
        val source = runCatching { LyricsSource.valueOf(cached.sourceName) }.getOrDefault(LyricsSource.LOCAL_LRC)
        LrcParser.parse(
            songId = songId,
            rawText = cached.rawContent,
            source = source,
            customOffsetMs = newOffset,
            lrcFilePath = cached.lrcFilePath
        )
    }

    suspend fun clearAllCachedLyrics() = withContext(Dispatchers.IO) {
        musicDao.clearAllLyricsCache()
    }

    suspend fun exportLrcToUri(
        song: Song,
        document: LyricsDocument,
        targetUri: Uri
    ): Boolean = withContext(Dispatchers.IO) {
        val content = formatExportableLrcContent(song, document)
        if (content.isBlank()) return@withContext false
        runCatching {
            context.contentResolver.openOutputStream(targetUri, "wt")?.use { out ->
                out.write(content.toByteArray(Charsets.UTF_8))
                out.flush()
            } ?: return@withContext false
            true
        }.getOrDefault(false)
    }

    private suspend fun cacheAndParse(
        songId: Long,
        rawContent: String,
        source: LyricsSource,
        lrcFilePath: String?,
        userOffsetMs: Long = 0L
    ): LyricsDocument {
        val doc = LrcParser.parse(
            songId = songId,
            rawText = rawContent,
            source = source,
            customOffsetMs = userOffsetMs,
            lrcFilePath = lrcFilePath
        )
        musicDao.upsertLyricsCache(
            LyricsCacheEntity(
                songId = songId,
                rawContent = rawContent,
                isSynced = doc.isSynced,
                hasWordSync = doc.hasWordSync,
                sourceName = doc.source.name,
                offsetMs = userOffsetMs,
                lrcFilePath = lrcFilePath
            )
        )
        return doc
    }

    private fun findLocalLrcFile(song: Song): File? {
        val safeArtist = sanitizeFileName(song.artist)
        val safeTitle = sanitizeFileName(song.title)
        val candidates = mutableListOf<File>()
        if (song.filePath.isNotBlank()) {
            val audioFile = File(song.filePath)
            val parentDir = audioFile.parentFile
            val baseName = audioFile.nameWithoutExtension
            if (parentDir != null) {
                candidates.add(File(parentDir, "$baseName.lrc"))
                candidates.add(File(parentDir, "$baseName.LRC"))
                if (safeArtist.isNotBlank() && safeTitle.isNotBlank()) {
                    candidates.add(File(parentDir, "$safeArtist - $safeTitle.lrc"))
                }
                if (safeTitle.isNotBlank()) {
                    candidates.add(File(parentDir, "$safeTitle.lrc"))
                }
                candidates.add(File(parentDir, "Lyrics/$baseName.lrc"))
                candidates.add(File(parentDir, "lyrics/$baseName.lrc"))
            }
        }
        val musicDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC)
        if (musicDir != null) {
            if (safeArtist.isNotBlank() && safeTitle.isNotBlank()) {
                candidates.add(File(musicDir, "Lyrics/$safeArtist - $safeTitle.lrc"))
            }
            if (safeTitle.isNotBlank()) {
                candidates.add(File(musicDir, "Lyrics/$safeTitle.lrc"))
            }
        }
        return candidates.firstOrNull { it.exists() && it.isFile && it.canRead() }
    }

    private fun sanitizeFileName(raw: String): String {
        return raw.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim()
    }

    companion object {
        fun formatExportableLrcContent(song: Song, document: LyricsDocument): String {
            if (document.lines.isEmpty() && document.rawText.isBlank()) return ""
            return buildString {
                if (song.title.isNotBlank()) appendLine("[ti:${song.title}]")
                if (song.artist.isNotBlank()) appendLine("[ar:${song.artist}]")
                if (song.album.isNotBlank()) appendLine("[al:${song.album}]")
                if (document.offsetMs != 0L) appendLine("[offset:${document.offsetMs}]")

                if (document.isSynced && document.lines.isNotEmpty()) {
                    for (line in document.lines) {
                        val lineTag = formatLrcTimestamp(line.startTimeMs)
                        if (line.hasWordTimestamps) {
                            append(lineTag)
                            line.words.forEachIndexed { idx, w ->
                                if (idx > 0) append(" ")
                                append(formatWordTimestamp(w.startTimeMs))
                                append(w.text.trim())
                            }
                            appendLine()
                        } else {
                            append(lineTag)
                            appendLine(line.text)
                        }
                        if (!line.translation.isNullOrBlank()) {
                            append(lineTag)
                            appendLine(line.translation)
                        }
                    }
                } else {
                    append(document.rawText.trim())
                    appendLine()
                }
            }.trimEnd() + "\n"
        }

        private fun formatLrcTimestamp(timeMs: Long): String {
            val safe = timeMs.coerceAtLeast(0L)
            val minutes = safe / 60_000L
            val seconds = (safe % 60_000L) / 1_000L
            val centis = (safe % 1_000L) / 10L
            return String.format(java.util.Locale.US, "[%02d:%02d.%02d]", minutes, seconds, centis)
        }

        private fun formatWordTimestamp(timeMs: Long): String {
            val safe = timeMs.coerceAtLeast(0L)
            val minutes = safe / 60_000L
            val seconds = (safe % 60_000L) / 1_000L
            val centis = (safe % 1_000L) / 10L
            return String.format(java.util.Locale.US, "<%02d:%02d.%02d>", minutes, seconds, centis)
        }
    }
}
