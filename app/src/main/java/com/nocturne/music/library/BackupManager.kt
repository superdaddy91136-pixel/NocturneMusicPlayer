package com.nocturne.music.library

import android.content.Context
import android.net.Uri
import androidx.room.withTransaction
import com.nocturne.music.database.MusicDao
import com.nocturne.music.database.NocturneDatabase
import com.nocturne.music.database.PlaylistEntity
import com.nocturne.music.database.PlaylistSongCrossRef
import com.nocturne.music.database.SongEntity
import com.nocturne.music.datastore.UserPreferencesRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class BackupManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val database: NocturneDatabase,
    private val musicDao: MusicDao,
    private val prefs: UserPreferencesRepository
) {

    suspend fun createBackupJson(): String = withContext(Dispatchers.IO) {
        val root = JSONObject()
        root.put("version", 2)

        val settings = prefs.userSettingsFlow.first()
        val settingsObj = JSONObject().apply {
            put("profileName", settings.profileName)
            put("profilePictureUri", settings.profilePictureUri ?: "")
            put("gaplessPlayback", settings.gaplessPlayback)
            put("crossfadeDurationSec", settings.crossfadeDurationSec)
            put("isLibraryGridView", settings.isLibraryGridView)
            put("isLibraryLandingGridView", settings.isLibraryLandingGridView)
            put("volumeNormalization", settings.volumeNormalization)
            put("normalizationPreampDb", settings.normalizationPreampDb.toDouble())
            put("resumeOnBluetoothConnect", settings.resumeOnBluetoothConnect)
            put("pauseOnZeroVolume", settings.pauseOnZeroVolume)
            put("rememberPlaybackPosition", settings.rememberPlaybackPosition)
            put("defaultPlaybackSpeed", settings.defaultPlaybackSpeed.toDouble())
            put("autoFetchOnlineLyrics", settings.autoFetchOnlineLyrics)
            put("preferEmbeddedLyrics", settings.preferEmbeddedLyrics)
            put("wordLevelKaraokeHighlight", settings.wordLevelKaraokeHighlight)
            put("keepScreenOnDuringLyrics", settings.keepScreenOnDuringLyrics)
            put("lyricsFontSize", settings.lyricsFontSize.name)
            put("dynamicBackgroundStyle", settings.dynamicBackgroundStyle.name)
            put("highQualityArtworkCache", settings.highQualityArtworkCache)
            put("smoothArtworkTransitions", settings.smoothArtworkTransitions)
            put("reducedMotion", settings.reducedMotion)
            put("minimumTrackDurationSec", settings.minimumTrackDurationSec)
            put("ignoreRingtoneAndNotificationFolders", settings.ignoreRingtoneAndNotificationFolders)
            put("songSortOption", settings.songSortOption.name)
            put("songSortDirection", settings.songSortDirection.name)
            put("albumSortOption", settings.albumSortOption.name)
            put("artistSortOption", settings.artistSortOption.name)
        }
        root.put("settings", settingsObj)

        val eq = prefs.equalizerStateFlow.first()
        val eqObj = JSONObject().apply {
            put("enabled", eq.enabled)
            put("preset", eq.currentPresetName)
            put("bands", JSONArray(eq.bands.map { it.levelMillibels }))
            put("bassBoostStrength", eq.bassBoostStrength)
            put("virtualizerStrength", eq.virtualizerStrength)
            put("loudnessGainMb", eq.loudnessGainMb)
        }
        root.put("equalizer", eqObj)

        val allSongs = musicDao.getAllSongsOnce()
        val songsById = allSongs.associateBy { it.id }

        val favoritesArray = JSONArray()
        allSongs.filter { it.isFavorite }.forEach { song ->
            favoritesArray.put(song.toBackupDescriptor())
        }
        root.put("favoriteSongs", favoritesArray)

        val allRefs = musicDao.getAllPlaylistCrossRefsOnce().groupBy { it.playlistId }
        val playlistsArray = JSONArray()
        musicDao.getPlaylistsOnce().forEach { p ->
            val pObj = JSONObject()
            pObj.put("name", p.name)
            pObj.put("description", p.description)
            pObj.put("createdAtMs", p.createdAtMs)
            pObj.put("updatedAtMs", p.updatedAtMs)
            val songsArr = JSONArray()
            allRefs[p.playlistId].orEmpty().sortedBy { it.position }.forEach { ref ->
                val refObj = JSONObject()
                refObj.put("songId", ref.songId)
                refObj.put("position", ref.position)
                songsById[ref.songId]?.let { song ->
                    refObj.put("filePath", song.filePath)
                    refObj.put("title", song.title)
                    refObj.put("artist", song.artist)
                    refObj.put("album", song.album)
                }
                songsArr.put(refObj)
            }
            pObj.put("songs", songsArr)
            playlistsArray.put(pObj)
        }
        root.put("playlists", playlistsArray)

        root.toString()
    }

    suspend fun restoreBackup(uri: Uri): Boolean = withContext(Dispatchers.IO) {
        try {
            val jsonString = context.contentResolver.openInputStream(uri)?.use { inputStream ->
                BufferedReader(InputStreamReader(inputStream)).readText()
            } ?: return@withContext false

            val root = JSONObject(jsonString)
            if (!root.has("version")) return@withContext false

            if (root.has("settings")) {
                val settingsObj = root.getJSONObject("settings")
                val current = prefs.userSettingsFlow.first()
                val restored = current.copy(
                    profileName = settingsObj.optString("profileName", current.profileName),
                    profilePictureUri = settingsObj.optString("profilePictureUri", "")
                        .takeIf { it.isNotBlank() && it != "null" },
                    gaplessPlayback = settingsObj.optBoolean("gaplessPlayback", current.gaplessPlayback),
                    crossfadeDurationSec = settingsObj.optInt("crossfadeDurationSec", current.crossfadeDurationSec),
                    isLibraryGridView = settingsObj.optBoolean("isLibraryGridView", current.isLibraryGridView),
                    isLibraryLandingGridView = settingsObj.optBoolean("isLibraryLandingGridView", current.isLibraryLandingGridView),
                    volumeNormalization = settingsObj.optBoolean("volumeNormalization", current.volumeNormalization),
                    normalizationPreampDb = settingsObj.optDouble("normalizationPreampDb", current.normalizationPreampDb.toDouble()).toFloat(),
                    resumeOnBluetoothConnect = settingsObj.optBoolean("resumeOnBluetoothConnect", current.resumeOnBluetoothConnect),
                    pauseOnZeroVolume = settingsObj.optBoolean("pauseOnZeroVolume", current.pauseOnZeroVolume),
                    rememberPlaybackPosition = settingsObj.optBoolean("rememberPlaybackPosition", current.rememberPlaybackPosition),
                    defaultPlaybackSpeed = settingsObj.optDouble("defaultPlaybackSpeed", current.defaultPlaybackSpeed.toDouble()).toFloat(),
                    autoFetchOnlineLyrics = settingsObj.optBoolean("autoFetchOnlineLyrics", current.autoFetchOnlineLyrics),
                    preferEmbeddedLyrics = settingsObj.optBoolean("preferEmbeddedLyrics", current.preferEmbeddedLyrics),
                    wordLevelKaraokeHighlight = settingsObj.optBoolean("wordLevelKaraokeHighlight", current.wordLevelKaraokeHighlight),
                    keepScreenOnDuringLyrics = settingsObj.optBoolean("keepScreenOnDuringLyrics", current.keepScreenOnDuringLyrics),
                    lyricsFontSize = enumOrDefault(settingsObj.optString("lyricsFontSize", ""), current.lyricsFontSize),
                    dynamicBackgroundStyle = enumOrDefault(settingsObj.optString("dynamicBackgroundStyle", ""), current.dynamicBackgroundStyle),
                    highQualityArtworkCache = settingsObj.optBoolean("highQualityArtworkCache", current.highQualityArtworkCache),
                    smoothArtworkTransitions = settingsObj.optBoolean("smoothArtworkTransitions", current.smoothArtworkTransitions),
                    reducedMotion = settingsObj.optBoolean("reducedMotion", current.reducedMotion),
                    minimumTrackDurationSec = settingsObj.optInt("minimumTrackDurationSec", current.minimumTrackDurationSec),
                    ignoreRingtoneAndNotificationFolders = settingsObj.optBoolean("ignoreRingtoneAndNotificationFolders", current.ignoreRingtoneAndNotificationFolders),
                    songSortOption = enumOrDefault(settingsObj.optString("songSortOption", ""), current.songSortOption),
                    songSortDirection = enumOrDefault(settingsObj.optString("songSortDirection", ""), current.songSortDirection),
                    albumSortOption = enumOrDefault(settingsObj.optString("albumSortOption", ""), current.albumSortOption),
                    artistSortOption = enumOrDefault(settingsObj.optString("artistSortOption", ""), current.artistSortOption)
                )
                prefs.restoreSettingsFromBackup(restored)
            }

            if (root.has("equalizer")) {
                val eqObj = root.getJSONObject("equalizer")
                val bandsArr = eqObj.optJSONArray("bands")
                val bandLevels = if (bandsArr != null) {
                    (0 until bandsArr.length()).map { bandsArr.optInt(it, 0) }
                } else {
                    emptyList()
                }
                prefs.updateEqualizer(
                    enabled = eqObj.optBoolean("enabled", false),
                    presetName = eqObj.optString("preset", "Flat Reference"),
                    bandLevelsMb = bandLevels,
                    bassBoost = eqObj.optInt("bassBoostStrength", 0),
                    virtualizer = eqObj.optInt("virtualizerStrength", 0),
                    loudnessMb = eqObj.optInt("loudnessGainMb", 0)
                )
            }

            database.withTransaction {
                val allSongs = musicDao.getAllSongsOnce()
                val songsById = allSongs.associateBy { it.id }
                val songsByPath = allSongs.filter { it.filePath.isNotBlank() }.associateBy { it.filePath }
                val songsByMeta = allSongs.associateBy {
                    Triple(it.title.lowercase(), it.artist.lowercase(), it.album.lowercase())
                }

                fun resolveSongId(entry: Any?): Long? = when (entry) {
                    is Number -> entry.toLong().takeIf { it in songsById }
                    is JSONObject -> {
                        val rawId = entry.optLong("songId", -1L)
                        val path = entry.optString("filePath", "")
                        val title = entry.optString("title", "").lowercase()
                        val artist = entry.optString("artist", "").lowercase()
                        val album = entry.optString("album", "").lowercase()
                        songsByPath[path]?.id
                            ?: songsByMeta[Triple(title, artist, album)]?.id
                            ?: rawId.takeIf { it in songsById }
                    }
                    else -> null
                }

                if (root.has("favoriteSongs")) {
                    val favs = root.getJSONArray("favoriteSongs")
                    val resolvedFavIds = (0 until favs.length())
                        .mapNotNull { resolveSongId(favs.opt(it)) }
                        .distinct()
                    resolvedFavIds.chunked(500).forEach { chunk ->
                        musicDao.markSongsFavorite(chunk)
                    }
                }

                if (root.has("playlists")) {
                    val existingByName = musicDao.getPlaylistsOnce()
                        .associateBy { it.name.trim().lowercase() }
                    val playlistsArr = root.getJSONArray("playlists")
                    for (i in 0 until playlistsArr.length()) {
                        val pObj = playlistsArr.getJSONObject(i)
                        val name = pObj.optString("name", "Untitled Playlist").trim().ifBlank { "Untitled Playlist" }
                        val description = pObj.optString("description", "")
                        val existing = existingByName[name.lowercase()]
                        val playlistId = if (existing != null) {
                            musicDao.renamePlaylist(existing.playlistId, name, description, System.currentTimeMillis())
                            existing.playlistId
                        } else {
                            musicDao.insertPlaylist(
                                PlaylistEntity(
                                    name = name,
                                    description = description,
                                    createdAtMs = pObj.optLong("createdAtMs", System.currentTimeMillis()),
                                    updatedAtMs = pObj.optLong("updatedAtMs", System.currentTimeMillis())
                                )
                            )
                        }

                        val songsArr = pObj.optJSONArray("songs") ?: continue
                        val existingIds = musicDao.getPlaylistCrossRefsOnce(playlistId)
                            .mapTo(HashSet()) { it.songId }
                        var nextPos = musicDao.getMaxPositionInPlaylist(playlistId) + 1
                        val toInsert = mutableListOf<PlaylistSongCrossRef>()
                        for (j in 0 until songsArr.length()) {
                            val refObj = songsArr.optJSONObject(j) ?: continue
                            val resolvedId = resolveSongId(refObj) ?: continue
                            if (existingIds.add(resolvedId)) {
                                toInsert.add(
                                    PlaylistSongCrossRef(
                                        playlistId = playlistId,
                                        songId = resolvedId,
                                        position = nextPos++
                                    )
                                )
                            }
                        }
                        if (toInsert.isNotEmpty()) {
                            musicDao.insertPlaylistSongCrossRefs(toInsert)
                        }
                    }
                }
            }

            true
        } catch (ce: CancellationException) {
            throw ce
        } catch (e: Exception) {
            e.printStackTrace()
            false
        }
    }

    private fun SongEntity.toBackupDescriptor(): JSONObject = JSONObject().apply {
        put("songId", id)
        put("filePath", filePath)
        put("title", title)
        put("artist", artist)
        put("album", album)
    }

    private inline fun <reified T : Enum<T>> enumOrDefault(raw: String, fallback: T): T {
        if (raw.isBlank()) return fallback
        return runCatching { enumValueOf<T>(raw) }.getOrDefault(fallback)
    }
}
