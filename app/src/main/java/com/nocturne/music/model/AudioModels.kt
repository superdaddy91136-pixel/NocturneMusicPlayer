package com.nocturne.music.model

import androidx.compose.runtime.Immutable

@Immutable
data class Song(
    val id: Long,
    val title: String,
    val artist: String,
    val artistId: Long,
    val album: String,
    val albumId: Long,
    val genre: String = "Unknown Genre",
    val durationMs: Long,
    val trackNumber: Int = 0,
    val discNumber: Int = 1,
    val year: Int = 0,
    val dateAddedSec: Long = 0L,
    val dateModifiedSec: Long = 0L,
    val sizeBytes: Long = 0L,
    val mimeType: String = "audio/mpeg",
    val bitrateKbps: Int = 0,
    val sampleRateHz: Int = 0,
    val channels: Int = 2,
    val filePath: String,
    val folderPath: String,
    val folderName: String,
    val contentUri: String,
    val albumArtUri: String?,
    val isFavorite: Boolean = false,
    val playCount: Int = 0,
    val lastPlayedAtMs: Long = 0L,
    val replayGainDb: Float = 0f,
    val customArtworkUpdatedAtMs: Long = 0L
) {
    val audioQualityBadge: String
        get() {
            val ext = filePath.substringAfterLast('.', "").uppercase()
            val isLossless = ext in listOf("FLAC", "WAV", "ALAC", "APE", "WV", "DSD", "DSF") ||
                mimeType.contains("flac", ignoreCase = true) ||
                mimeType.contains("wav", ignoreCase = true)
            val formatLabel = when {
                ext.isNotBlank() && ext.length <= 5 -> ext
                mimeType.contains("flac", true) -> "FLAC"
                mimeType.contains("mp4", true) || mimeType.contains("m4a", true) -> "AAC"
                mimeType.contains("ogg", true) || mimeType.contains("opus", true) -> "OPUS"
                mimeType.contains("wav", true) -> "WAV"
                else -> "MP3"
            }
            return buildString {
                append(formatLabel)
                if (sampleRateHz > 0) {
                    val khz = sampleRateHz / 1000f
                    val formattedKhz = if (sampleRateHz % 1000 == 0) "${sampleRateHz / 1000}" else String.format("%.1f", khz)
                    append(" • ${formattedKhz}kHz")
                }
                if (bitrateKbps > 0) {
                    append(" • ${bitrateKbps}kbps")
                } else if (isLossless) {
                    append(" • Lossless")
                }
            }
        }
}

@Immutable
data class Album(
    val id: Long,
    val title: String,
    val artist: String,
    val artistId: Long,
    val year: Int,
    val songCount: Int,
    val totalDurationMs: Long,
    val albumArtUri: String?,
    val isFavorite: Boolean = false,
    val isPinned: Boolean = false,
    val pinnedAtMs: Long? = null,
    val songs: List<Song> = emptyList()
)

@Immutable
data class Artist(
    val id: Long,
    val name: String,
    val albumCount: Int,
    val songCount: Int,
    val totalDurationMs: Long,
    val artworkUri: String?,
    val isFavorite: Boolean = false,
    val albums: List<Album> = emptyList(),
    val songs: List<Song> = emptyList()
)

@Immutable
data class Playlist(
    val id: Long,
    val name: String,
    val description: String = "",
    val createdAtMs: Long,
    val updatedAtMs: Long,
    val songCount: Int,
    val totalDurationMs: Long,
    val coverArtUri: String?,
    val songs: List<Song> = emptyList()
)

@Immutable
data class Genre(
    val name: String,
    val songCount: Int,
    val totalDurationMs: Long,
    val artworkUri: String?,
    val songs: List<Song> = emptyList()
)

@Immutable
data class MusicFolder(
    val path: String,
    val name: String,
    val songCount: Int,
    val totalDurationMs: Long,
    val isExcluded: Boolean = false,
    val songs: List<Song> = emptyList()
)

@Immutable
data class ListeningHistoryEntry(
    val historyId: Long,
    val song: Song,
    val playedAtMs: Long,
    val listenedDurationMs: Long
)

@Immutable
sealed interface QuickPickItem {
    val key: String
    val lastPlayedAtMs: Long

    @Immutable
    data class AlbumItem(
        val album: Album,
        val lastPlayedSong: Song
    ) : QuickPickItem {
        override val key: String = "qp_album_${album.id}"
        override val lastPlayedAtMs: Long = lastPlayedSong.lastPlayedAtMs
    }

    @Immutable
    data class SongItem(
        val song: Song
    ) : QuickPickItem {
        override val key: String = "qp_song_${song.id}"
        override val lastPlayedAtMs: Long = song.lastPlayedAtMs
    }
}

@Immutable
data class SearchResults(
    val query: String = "",
    val songs: List<Song> = emptyList(),
    val albums: List<Album> = emptyList(),
    val artists: List<Artist> = emptyList(),
    val playlists: List<Playlist> = emptyList(),
    val genres: List<Genre> = emptyList()
) {
    val isEmpty: Boolean
        get() = songs.isEmpty() && albums.isEmpty() && artists.isEmpty() &&
            playlists.isEmpty() && genres.isEmpty()

    val totalMatches: Int
        get() = songs.size + albums.size + artists.size + playlists.size + genres.size
}

enum class SmartPlaylistType(val id: String, val title: String, val subtitle: String) {
    MOST_PLAYED("smart_most_played", "Most Played", "Your heavy rotation tracks"),
    HIRES_LOSSLESS("smart_hires_lossless", "Hi-Res & Lossless", "FLAC, WAV & high sample-rate masters"),
    FORGOTTEN_FAVORITES("smart_forgotten_favorites", "Forgotten Favorites", "Starred gems you haven't spun lately"),
    RECENTLY_ADDED("smart_recently_added", "Fresh Arrivals", "Latest tracks indexed on device")
}

@Immutable
data class SmartPlaylist(
    val type: SmartPlaylistType,
    val songs: List<Song>
) {
    val id: String get() = type.id
    val title: String get() = type.title
    val subtitle: String get() = type.subtitle
    val songCount: Int get() = songs.size
    val totalDurationMs: Long get() = songs.sumOf { it.durationMs }
    val artworkUri: String? get() = songs.firstNotNullOfOrNull { it.albumArtUri }
}

enum class StatsPeriod(val label: String, val windowMs: Long?) {
    THIS_WEEK("7 Days", 7L * 24L * 60L * 60L * 1000L),
    THIS_MONTH("30 Days", 30L * 24L * 60L * 60L * 1000L),
    ALL_TIME("All Time", null)
}

@Immutable
data class TopSongStat(
    val song: Song,
    val playCount: Int,
    val listenedDurationMs: Long
)

@Immutable
data class TopAlbumStat(
    val albumId: Long,
    val title: String,
    val artist: String,
    val artworkUri: String?,
    val playCount: Int,
    val listenedDurationMs: Long
)

@Immutable
data class TopArtistStat(
    val artistId: Long,
    val name: String,
    val artworkUri: String?,
    val playCount: Int,
    val listenedDurationMs: Long
)

@Immutable
data class ListeningStats(
    val period: StatsPeriod,
    val totalPlayCount: Int = 0,
    val totalListenedMs: Long = 0L,
    val uniqueSongsCount: Int = 0,
    val topSongs: List<TopSongStat> = emptyList(),
    val topAlbums: List<TopAlbumStat> = emptyList(),
    val topArtists: List<TopArtistStat> = emptyList()
)

@Immutable
data class FolderTreeNode(
    val path: String,
    val name: String,
    val songCount: Int,
    val subfolderCount: Int,
    val totalDurationMs: Long,
    val isExcluded: Boolean,
    val previewArtworkUri: String?
)

@Immutable
data class FolderTreeSnapshot(
    val rootPath: String,
    val currentPath: String,
    val parentPath: String?,
    val breadcrumbs: List<Pair<String, String>>,
    val subfolders: List<FolderTreeNode>,
    val directSongs: List<Song>,
    val recursiveSongs: List<Song>
)
