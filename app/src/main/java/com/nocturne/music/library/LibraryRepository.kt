package com.nocturne.music.library

import com.nocturne.music.database.ExcludedFolderEntity
import com.nocturne.music.database.FavoriteAlbumEntity
import com.nocturne.music.database.FavoriteArtistEntity
import com.nocturne.music.database.MusicDao
import com.nocturne.music.database.PlayHistoryEntity
import com.nocturne.music.database.PinnedAlbumEntity
import com.nocturne.music.database.PlaylistEntity
import com.nocturne.music.database.PlaylistSongCrossRef
import com.nocturne.music.database.SearchHistoryEntity
import com.nocturne.music.datastore.UserPreferencesRepository
import com.nocturne.music.model.Album
import com.nocturne.music.model.AlbumSortOption
import com.nocturne.music.model.Artist
import com.nocturne.music.model.ArtistSortOption
import com.nocturne.music.model.FolderTreeNode
import com.nocturne.music.model.FolderTreeSnapshot
import com.nocturne.music.model.Genre
import com.nocturne.music.model.ListeningHistoryEntry
import com.nocturne.music.model.ListeningStats
import com.nocturne.music.model.MusicFolder
import com.nocturne.music.model.Playlist
import com.nocturne.music.model.QuickPickItem
import com.nocturne.music.model.SearchResults
import com.nocturne.music.model.SmartPlaylist
import com.nocturne.music.model.SmartPlaylistType
import com.nocturne.music.model.Song
import com.nocturne.music.model.SongSortOption
import com.nocturne.music.model.SortDirection
import com.nocturne.music.model.StatsPeriod
import com.nocturne.music.model.TopAlbumStat
import com.nocturne.music.model.TopArtistStat
import com.nocturne.music.model.TopSongStat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.shareIn
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LibraryRepository @Inject constructor(
    private val musicDao: MusicDao,
    private val mediaStoreScanner: MediaStoreScanner,
    private val preferencesRepository: UserPreferencesRepository,
    private val audioTagWriter: AudioTagWriter
) {
    private val repositoryScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val scanMutex = Mutex()
    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _lastScanCount = MutableStateFlow(0)
    val lastScanCount: StateFlow<Int> = _lastScanCount.asStateFlow()

    private val rawSongsFlow: Flow<List<Song>> = combine(
        musicDao.observeAllSongs(),
        musicDao.observeAllCustomArtwork()
    ) { entities, customArt ->
        val artMap = customArt.associateBy { it.songId }
        entities.map { entity ->
            val model = entity.toDomainModel()
            artMap[model.id]?.let { custom ->
                model.copy(
                    albumArtUri = custom.artworkPath,
                    customArtworkUpdatedAtMs = custom.updatedAtMs
                )
            } ?: model
        }
    }
        .flowOn(Dispatchers.Default)
        .shareIn(repositoryScope, SharingStarted.WhileSubscribed(5000), replay = 1)

    val songsFlow: Flow<List<Song>> = combine(
        rawSongsFlow,
        preferencesRepository.userSettingsFlow
            .map { it.songSortOption to it.songSortDirection }
            .distinctUntilChanged()
    ) { songs, (sortOption, sortDirection) ->
        sortSongs(songs, sortOption, sortDirection)
    }.flowOn(Dispatchers.Default)

    val favoriteSongsFlow: Flow<List<Song>> = rawSongsFlow.map { songs ->
        songs.filter { it.isFavorite }.sortedBy { it.title.lowercase() }
    }.flowOn(Dispatchers.Default)

    val recentlyPlayedSongsFlow: Flow<List<Song>> = rawSongsFlow.map { songs ->
        songs.filter { it.lastPlayedAtMs > 0 }
             .sortedByDescending { it.lastPlayedAtMs }
             .take(35)
    }.flowOn(Dispatchers.Default)

    val recentlyAddedSongsFlow: Flow<List<Song>> = rawSongsFlow.map { songs ->
        songs.sortedByDescending { it.dateAddedSec }.take(35)
    }.flowOn(Dispatchers.Default)

    val mostPlayedSongsFlow: Flow<List<Song>> = rawSongsFlow.map { songs ->
        songs.filter { it.playCount > 0 }
             .sortedWith(compareByDescending<Song> { it.playCount }.thenByDescending { it.lastPlayedAtMs })
             .take(35)
    }.flowOn(Dispatchers.Default)

    val albumsFlow: Flow<List<Album>> = combine(
        rawSongsFlow,
        musicDao.observeFavoriteAlbumIds(),
        musicDao.observePinnedAlbums(),
        preferencesRepository.userSettingsFlow
            .map { it.albumSortOption }
            .distinctUntilChanged()
    ) { songs, favAlbumIds, pinnedAlbums, albumSortOption ->
        val favSet = favAlbumIds.toHashSet()
        val pinnedMap = pinnedAlbums.associateBy({ it.albumId }, { it.pinnedAtMs })
        val grouped = songs.groupBy { it.albumId }
            .map { (albumId, albumSongs) ->
                val sortedTracks = albumSongs.sortedWith(
                    compareBy<Song> { it.discNumber }.thenBy { it.trackNumber }.thenBy { it.title.lowercase() }
                )
                val first = sortedTracks.first()
                Album(
                    id = albumId,
                    title = first.album,
                    artist = first.artist,
                    artistId = first.artistId,
                    year = sortedTracks.maxOfOrNull { it.year } ?: 0,
                    songCount = sortedTracks.size,
                    totalDurationMs = sortedTracks.sumOf { it.durationMs },
                    albumArtUri = sortedTracks.firstNotNullOfOrNull { it.albumArtUri },
                    isFavorite = albumId in favSet,
                    isPinned = pinnedMap.containsKey(albumId),
                    pinnedAtMs = pinnedMap[albumId],
                    songs = sortedTracks
                )
            }
        sortAlbums(grouped, albumSortOption)
    }
        .flowOn(Dispatchers.Default)
        .shareIn(repositoryScope, SharingStarted.WhileSubscribed(5000), replay = 1)

    val favoriteAlbumsFlow: Flow<List<Album>> = albumsFlow.map { albums ->
        albums.filter { it.isFavorite }
    }

    val recentQuickPicksFlow: Flow<List<QuickPickItem>> = combine(
        rawSongsFlow,
        albumsFlow
    ) { songs, albums ->
        buildRecentQuickPicks(songs = songs, albums = albums, limit = 8)
    }.flowOn(Dispatchers.Default)

    val artistsFlow: Flow<List<Artist>> = combine(
        rawSongsFlow,
        albumsFlow,
        musicDao.observeFavoriteArtistIds(),
        preferencesRepository.userSettingsFlow
            .map { it.artistSortOption }
            .distinctUntilChanged()
    ) { songs, albums, favArtistIds, artistSortOption ->
        val favSet = favArtistIds.toHashSet()
        val albumsByArtist = albums.groupBy { it.artistId }
        val grouped = songs.groupBy { it.artistId }
            .map { (artistId, artistSongs) ->
                val first = artistSongs.first()
                val artistAlbums = albumsByArtist[artistId].orEmpty()
                Artist(
                    id = artistId,
                    name = first.artist,
                    albumCount = artistAlbums.size,
                    songCount = artistSongs.size,
                    totalDurationMs = artistSongs.sumOf { it.durationMs },
                    artworkUri = artistSongs.firstNotNullOfOrNull { it.albumArtUri },
                    isFavorite = artistId in favSet,
                    albums = artistAlbums,
                    songs = artistSongs.sortedBy { it.title.lowercase() }
                )
            }
        sortArtists(grouped, artistSortOption)
    }.flowOn(Dispatchers.Default)

    val favoriteArtistsFlow: Flow<List<Artist>> = artistsFlow.map { artists ->
        artists.filter { it.isFavorite }
    }

    val playlistsFlow: Flow<List<Playlist>> = combine(
        musicDao.observePlaylists(),
        musicDao.observeAllPlaylistCrossRefs(),
        rawSongsFlow
    ) { playlists, crossRefs, songs ->
        val songMap = songs.associateBy { it.id }
        val refsByPlaylist = crossRefs.groupBy { it.playlistId }
        playlists.map { entity ->
            val orderedSongs = refsByPlaylist[entity.playlistId]
                .orEmpty()
                .sortedBy { it.position }
                .mapNotNull { ref -> songMap[ref.songId] }
            Playlist(
                id = entity.playlistId,
                name = entity.name,
                description = entity.description,
                createdAtMs = entity.createdAtMs,
                updatedAtMs = entity.updatedAtMs,
                songCount = orderedSongs.size,
                totalDurationMs = orderedSongs.sumOf { it.durationMs },
                coverArtUri = entity.customCoverUri ?: orderedSongs.firstNotNullOfOrNull { it.albumArtUri },
                songs = orderedSongs
            )
        }
    }.flowOn(Dispatchers.Default)

    val smartPlaylistsFlow: Flow<List<SmartPlaylist>> = rawSongsFlow.map { songs ->
        buildSmartPlaylists(songs)
    }.flowOn(Dispatchers.Default)

    val genresFlow: Flow<List<Genre>> = rawSongsFlow.map { songs ->
        songs.groupBy { it.genre.ifBlank { "Unspecified" } }
            .map { (genreName, genreSongs) ->
                Genre(
                    name = genreName,
                    songCount = genreSongs.size,
                    totalDurationMs = genreSongs.sumOf { it.durationMs },
                    artworkUri = genreSongs.firstNotNullOfOrNull { it.albumArtUri },
                    songs = genreSongs.sortedBy { it.title.lowercase() }
                )
            }
            .sortedByDescending { it.songCount }
    }.flowOn(Dispatchers.Default)

    val foldersFlow: Flow<List<MusicFolder>> = combine(
        rawSongsFlow,
        musicDao.observeExcludedFolders()
    ) { songs, excludedEntities ->
        val excludedPaths = excludedEntities.map { it.folderPath }.toSet()
        val activeFolders = songs.groupBy { it.folderPath }
            .map { (path, folderSongs) ->
                val folderName = folderSongs.firstOrNull()?.folderName
                    ?: File(path).name.ifBlank { path }
                MusicFolder(
                    path = path,
                    name = folderName,
                    songCount = folderSongs.size,
                    totalDurationMs = folderSongs.sumOf { it.durationMs },
                    isExcluded = path in excludedPaths,
                    songs = folderSongs.sortedBy { it.title.lowercase() }
                )
            }
            .sortedBy { it.name.lowercase() }

        val excludedOnly = excludedPaths
            .filter { path -> activeFolders.none { it.path == path } }
            .map { path ->
                MusicFolder(
                    path = path,
                    name = File(path).name.ifBlank { path },
                    songCount = 0,
                    totalDurationMs = 0L,
                    isExcluded = true,
                    songs = emptyList()
                )
            }
        activeFolders + excludedOnly
    }.flowOn(Dispatchers.Default)

    val fullListeningHistoryFlow: Flow<List<ListeningHistoryEntry>> = combine(
        musicDao.observePlayHistory(5000),
        rawSongsFlow
    ) { historyEntities, songs ->
        val songMap = songs.associateBy { it.id }
        historyEntities.mapNotNull { entry ->
            val song = songMap[entry.songId] ?: return@mapNotNull null
            ListeningHistoryEntry(
                historyId = entry.historyId,
                song = song,
                playedAtMs = entry.playedAtMs,
                listenedDurationMs = entry.listenedDurationMs
            )
        }
    }
        .flowOn(Dispatchers.Default)
        .shareIn(repositoryScope, SharingStarted.WhileSubscribed(5000), replay = 1)

    val listeningHistoryFlow: Flow<List<ListeningHistoryEntry>> = fullListeningHistoryFlow.map { entries ->
        entries.take(100)
    }.flowOn(Dispatchers.Default)

    val searchHistoryFlow: Flow<List<String>> = musicDao.observeSearchHistory()
        .map { list -> list.map { it.query } }

    val excludedFoldersFlow: Flow<List<String>> = musicDao.observeExcludedFolders()
        .map { list -> list.map { it.folderPath } }

    suspend fun refreshLibraryFromMediaStore(): Int = withContext(Dispatchers.IO) {
        scanMutex.withLock {
            _isScanning.value = true
            try {
                val settings = preferencesRepository.userSettingsFlow.first()
                val excluded = musicDao.getExcludedFolderPathsOnce().toSet()
                val existingSongs = musicDao.getAllSongsOnce().associateBy { it.id }

                val scanResult = mediaStoreScanner.scanDeviceMusic(
                    minDurationSec = settings.minimumTrackDurationSec,
                    ignoreRingtones = settings.ignoreRingtoneAndNotificationFolders,
                    excludedFolders = excluded,
                    existingSongsById = existingSongs
                )

                if (scanResult.succeeded) {
                    musicDao.syncScannedSongs(scanResult.songs)
                    _lastScanCount.value = scanResult.songs.size
                    scanResult.songs.size
                } else {
                    _lastScanCount.value
                }
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun searchLibrary(
        query: String,
        songs: List<Song>,
        albums: List<Album>,
        artists: List<Artist>,
        playlists: List<Playlist>,
        genres: List<Genre>
    ): SearchResults {
        val trimmed = query.trim()
        if (trimmed.isEmpty()) return SearchResults()
        val tokens = trimmed.lowercase().split("\\s+".toRegex()).filter { it.isNotBlank() }

        val matchedSongs = songs.filter { song ->
            val hay = "${song.title} ${song.artist} ${song.album} ${song.genre} ${song.folderName}".lowercase()
            tokens.all { hay.contains(it) }
        }.take(40)

        val matchedAlbums = albums.filter { album ->
            val hay = "${album.title} ${album.artist} ${album.year}".lowercase()
            tokens.all { hay.contains(it) }
        }.take(20)

        val matchedArtists = artists.filter { artist ->
            val hay = artist.name.lowercase()
            tokens.all { hay.contains(it) }
        }.take(20)

        val matchedPlaylists = playlists.filter { playlist ->
            val hay = "${playlist.name} ${playlist.description}".lowercase()
            tokens.all { hay.contains(it) }
        }.take(15)

        val matchedGenres = genres.filter { genre ->
            val hay = genre.name.lowercase()
            tokens.all { hay.contains(it) }
        }.take(15)

        return SearchResults(
            query = trimmed,
            songs = matchedSongs,
            albums = matchedAlbums,
            artists = matchedArtists,
            playlists = matchedPlaylists,
            genres = matchedGenres
        )
    }

    suspend fun toggleSongFavorite(songId: Long): Boolean = withContext(Dispatchers.IO) {
        val song = musicDao.getSongById(songId) ?: return@withContext false
        val newFav = !song.isFavorite
        musicDao.updateSongFavorite(songId, newFav)
        newFav
    }

    suspend fun toggleAlbumFavorite(albumId: Long, currentlyFavorite: Boolean) = withContext(Dispatchers.IO) {
        if (currentlyFavorite) {
            musicDao.removeFavoriteAlbum(albumId)
        } else {
            musicDao.addFavoriteAlbum(FavoriteAlbumEntity(albumId = albumId))
        }
    }

    suspend fun toggleAlbumPinned(albumId: Long, currentlyPinned: Boolean) = withContext(Dispatchers.IO) {
        if (currentlyPinned) {
            musicDao.removePinnedAlbum(albumId)
        } else {
            musicDao.addPinnedAlbum(PinnedAlbumEntity(albumId = albumId))
        }
    }

    suspend fun toggleArtistFavorite(artistId: Long, currentlyFavorite: Boolean) = withContext(Dispatchers.IO) {
        if (currentlyFavorite) {
            musicDao.removeFavoriteArtist(artistId)
        } else {
            musicDao.addFavoriteArtist(FavoriteArtistEntity(artistId = artistId))
        }
    }

    suspend fun recordSongPlayed(songId: Long, listenedDurationMs: Long = 0L): Long = withContext(Dispatchers.IO) {
        val now = System.currentTimeMillis()
        musicDao.incrementPlayCount(songId, now)
        musicDao.insertPlayHistory(
            PlayHistoryEntity(
                songId = songId,
                playedAtMs = now,
                listenedDurationMs = listenedDurationMs
            )
        )
    }

    suspend fun updatePlayHistoryDuration(historyId: Long, listenedDurationMs: Long) = withContext(Dispatchers.IO) {
        if (historyId <= 0L || listenedDurationMs < 0L) return@withContext
        musicDao.updatePlayHistoryDuration(historyId, listenedDurationMs)
    }

    suspend fun createPlaylist(name: String, description: String = "", initialSongIds: List<Long> = emptyList()): Long =
        withContext(Dispatchers.IO) {
            val trimmedName = name.trim().ifBlank { "Untitled Playlist" }
            val playlistId = musicDao.insertPlaylist(
                PlaylistEntity(
                    name = trimmedName,
                    description = description.trim()
                )
            )
            if (initialSongIds.isNotEmpty()) {
                val crossRefs = initialSongIds.distinct().mapIndexed { index, songId ->
                    PlaylistSongCrossRef(
                        playlistId = playlistId,
                        songId = songId,
                        position = index
                    )
                }
                musicDao.insertPlaylistSongCrossRefs(crossRefs)
            }
            playlistId
        }

    suspend fun renamePlaylist(playlistId: Long, newName: String, newDescription: String) = withContext(Dispatchers.IO) {
        musicDao.renamePlaylist(
            playlistId = playlistId,
            name = newName.trim().ifBlank { "Untitled Playlist" },
            description = newDescription.trim(),
            updatedAtMs = System.currentTimeMillis()
        )
    }

    suspend fun deletePlaylist(playlistId: Long) = withContext(Dispatchers.IO) {
        musicDao.deletePlaylistAndSongs(playlistId)
    }

    suspend fun addSongToPlaylist(playlistId: Long, songId: Long) = withContext(Dispatchers.IO) {
        if (musicDao.countSongInPlaylist(playlistId, songId) > 0) return@withContext
        val nextPos = musicDao.getMaxPositionInPlaylist(playlistId) + 1
        musicDao.insertPlaylistSongCrossRef(
            PlaylistSongCrossRef(
                playlistId = playlistId,
                songId = songId,
                position = nextPos
            )
        )
        musicDao.touchPlaylist(playlistId, System.currentTimeMillis())
    }

    suspend fun addSongsToPlaylist(playlistId: Long, songIds: List<Long>): Int = withContext(Dispatchers.IO) {
        if (songIds.isEmpty()) return@withContext 0
        val existingIds = musicDao.getPlaylistCrossRefsOnce(playlistId).mapTo(HashSet()) { it.songId }
        val toAdd = songIds.distinct().filter { it !in existingIds }
        if (toAdd.isEmpty()) return@withContext 0
        var pos = musicDao.getMaxPositionInPlaylist(playlistId) + 1
        val refs = toAdd.map { songId ->
            PlaylistSongCrossRef(
                playlistId = playlistId,
                songId = songId,
                position = pos++
            )
        }
        musicDao.insertPlaylistSongCrossRefs(refs)
        musicDao.touchPlaylist(playlistId, System.currentTimeMillis())
        toAdd.size
    }

    suspend fun markSongsFavorite(songIds: List<Long>) = withContext(Dispatchers.IO) {
        if (songIds.isEmpty()) return@withContext
        songIds.distinct().chunked(500).forEach { chunk ->
            musicDao.markSongsFavorite(chunk)
        }
    }

    suspend fun removeSongFromPlaylist(playlistId: Long, songId: Long) = withContext(Dispatchers.IO) {
        musicDao.removeSongFromPlaylist(playlistId, songId)
        musicDao.touchPlaylist(playlistId, System.currentTimeMillis())
    }

    suspend fun reorderPlaylistSongs(playlistId: Long, orderedSongIds: List<Long>) = withContext(Dispatchers.IO) {
        val existingAddedAt = musicDao.getPlaylistCrossRefsOnce(playlistId)
            .associate { it.songId to it.addedAtMs }
        val crossRefs = orderedSongIds.distinct().mapIndexed { idx, songId ->
            PlaylistSongCrossRef(
                playlistId = playlistId,
                songId = songId,
                position = idx,
                addedAtMs = existingAddedAt[songId] ?: System.currentTimeMillis()
            )
        }
        musicDao.replacePlaylistSongs(
            playlistId = playlistId,
            crossRefs = crossRefs,
            updatedAtMs = System.currentTimeMillis()
        )
    }

    suspend fun updateSongMetadata(
        songId: Long,
        title: String,
        artist: String,
        album: String,
        genre: String,
        year: Int?,
        writeToFile: Boolean = false
    ): AudioFileWriteResult = withContext(Dispatchers.IO) {
        musicDao.updateSongMetadataOverrides(
            songId = songId,
            title = title.trim().takeIf { it.isNotBlank() },
            artist = artist.trim().takeIf { it.isNotBlank() },
            album = album.trim().takeIf { it.isNotBlank() },
            genre = genre.trim().takeIf { it.isNotBlank() },
            year = year?.takeIf { it > 0 }
        )
        if (!writeToFile) return@withContext AudioFileWriteResult.Success
        val entity = musicDao.getSongById(songId)
            ?: return@withContext AudioFileWriteResult.Failure("Song record not found")
        audioTagWriter.writeAudioTags(
            filePath = entity.filePath,
            contentUriString = entity.contentUri,
            title = title,
            artist = artist,
            album = album,
            genre = genre,
            year = year
        )
    }

    suspend fun setCustomArtwork(songId: Long, artworkPath: String) = withContext(Dispatchers.IO) {
        musicDao.upsertCustomArtwork(com.nocturne.music.database.CustomArtworkEntity(songId, artworkPath))
    }

    suspend fun removeCustomArtwork(songId: Long) = withContext(Dispatchers.IO) {
        musicDao.deleteCustomArtwork(songId)
    }

    suspend fun enrichSongAudioSpecs(song: Song) = withContext(Dispatchers.IO) {
        val specs = mediaStoreScanner.inspectExtendedAudioSpecs(song.contentUri, song.filePath)
        musicDao.updateExtendedAudioSpecs(
            songId = song.id,
            bitrateKbps = specs.bitrateKbps.takeIf { it > 0 } ?: song.bitrateKbps,
            sampleRateHz = specs.sampleRateHz,
            channels = specs.channels,
            replayGainDb = specs.replayGainDb
        )
    }

    suspend fun excludeFolder(folderPath: String) = withContext(Dispatchers.IO) {
        musicDao.addExcludedFolder(ExcludedFolderEntity(folderPath = folderPath))
        refreshLibraryFromMediaStore()
    }

    suspend fun includeFolder(folderPath: String) = withContext(Dispatchers.IO) {
        musicDao.removeExcludedFolder(folderPath)
        refreshLibraryFromMediaStore()
    }

    suspend fun saveSearchQuery(query: String) = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.length >= 2) {
            musicDao.upsertSearchQuery(SearchHistoryEntity(query = trimmed))
        }
    }

    suspend fun deleteSearchQuery(query: String) = withContext(Dispatchers.IO) {
        musicDao.deleteSearchQuery(query)
    }

    suspend fun clearSearchHistory() = withContext(Dispatchers.IO) {
        musicDao.clearSearchHistory()
    }

    suspend fun clearPlayHistory() = withContext(Dispatchers.IO) {
        musicDao.clearPlayHistory()
    }

    suspend fun getSongsByIdsOrdered(songIds: List<Long>): List<Song> = withContext(Dispatchers.IO) {
        if (songIds.isEmpty()) return@withContext emptyList()
        val artMap = musicDao.getAllCustomArtworkOnce().associateBy { it.songId }
        val map = songIds.distinct()
            .chunked(500)
            .flatMap { chunk -> musicDao.getSongsByIds(chunk) }
            .associate { entity ->
                val model = entity.toDomainModel()
                val custom = artMap[model.id]
                val resolved = if (custom != null) {
                    model.copy(
                        albumArtUri = custom.artworkPath,
                        customArtworkUpdatedAtMs = custom.updatedAtMs
                    )
                } else {
                    model
                }
                resolved.id to resolved
            }
        songIds.mapNotNull { map[it] }
    }

    companion object {
        fun sortSongs(
            songs: List<Song>,
            option: SongSortOption,
            direction: SortDirection
        ): List<Song> {
            val comparator: Comparator<Song> = when (option) {
                SongSortOption.TITLE -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.title }
                SongSortOption.ARTIST -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.artist }
                SongSortOption.ALBUM -> compareBy(String.CASE_INSENSITIVE_ORDER) { it.album }
                SongSortOption.DATE_ADDED -> compareBy { it.dateAddedSec }
                SongSortOption.DURATION -> compareBy { it.durationMs }
                SongSortOption.YEAR -> compareBy { it.year }
                SongSortOption.PLAY_COUNT -> compareBy { it.playCount }
            }
            val finalComparator = if (direction == SortDirection.DESCENDING) {
                comparator.reversed()
            } else {
                comparator
            }
            return songs.sortedWith(finalComparator)
        }

        fun sortAlbums(albums: List<Album>, option: AlbumSortOption): List<Album> = when (option) {
            AlbumSortOption.TITLE -> albums.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.title })
            AlbumSortOption.ARTIST -> albums.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.artist })
            AlbumSortOption.YEAR -> albums.sortedByDescending { it.year }
            AlbumSortOption.SONG_COUNT -> albums.sortedByDescending { it.songCount }
        }

        fun sortArtists(artists: List<Artist>, option: ArtistSortOption): List<Artist> = when (option) {
            ArtistSortOption.NAME -> artists.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.name })
            ArtistSortOption.SONG_COUNT -> artists.sortedByDescending { it.songCount }
            ArtistSortOption.ALBUM_COUNT -> artists.sortedByDescending { it.albumCount }
        }

        fun buildRecentQuickPicks(
            songs: List<Song>,
            albums: List<Album>,
            limit: Int = 8
        ): List<QuickPickItem> {
            if (songs.isEmpty() || limit <= 0) return emptyList()
            val albumsById = albums.associateBy { it.id }
            val seenAlbumIds = HashSet<Long>()
            val result = ArrayList<QuickPickItem>(limit)

            val playedSongs = songs
                .asSequence()
                .filter { it.lastPlayedAtMs > 0L }
                .sortedByDescending { it.lastPlayedAtMs }

            for (song in playedSongs) {
                val album = albumsById[song.albumId]
                if (album != null && album.songCount > 1) {
                    if (seenAlbumIds.add(album.id)) {
                        result.add(
                            QuickPickItem.AlbumItem(
                                album = album,
                                lastPlayedSong = song
                            )
                        )
                    }
                } else {
                    result.add(QuickPickItem.SongItem(song = song))
                }
                if (result.size >= limit) break
            }
            return result
        }

        fun buildSmartPlaylists(songs: List<Song>): List<SmartPlaylist> {
            if (songs.isEmpty()) return emptyList()
            val mostPlayed = songs
                .asSequence()
                .filter { it.playCount > 0 }
                .sortedWith(compareByDescending<Song> { it.playCount }.thenByDescending { it.lastPlayedAtMs })
                .take(40)
                .toList()

            val losslessExtensions = setOf("FLAC", "WAV", "ALAC", "APE", "WV", "DSD", "DSF")
            val hires = songs
                .asSequence()
                .filter { song ->
                    val ext = song.filePath.substringAfterLast('.', "").uppercase()
                    ext in losslessExtensions ||
                        song.mimeType.contains("flac", ignoreCase = true) ||
                        song.mimeType.contains("wav", ignoreCase = true) ||
                        song.sampleRateHz > 44100 ||
                        song.bitrateKbps >= 320
                }
                .sortedWith(compareByDescending<Song> { it.sampleRateHz }.thenByDescending { it.bitrateKbps }.thenBy { it.title.lowercase() })
                .take(60)
                .toList()

            val forgottenFavorites = songs
                .asSequence()
                .filter { it.isFavorite }
                .sortedWith(compareBy<Song> { it.lastPlayedAtMs }.thenBy { it.playCount }.thenBy { it.title.lowercase() })
                .take(40)
                .toList()

            val recentlyAdded = songs
                .asSequence()
                .sortedByDescending { it.dateAddedSec }
                .take(40)
                .toList()

            return listOfNotNull(
                mostPlayed.takeIf { it.isNotEmpty() }?.let { SmartPlaylist(SmartPlaylistType.MOST_PLAYED, it) },
                hires.takeIf { it.isNotEmpty() }?.let { SmartPlaylist(SmartPlaylistType.HIRES_LOSSLESS, it) },
                forgottenFavorites.takeIf { it.isNotEmpty() }?.let { SmartPlaylist(SmartPlaylistType.FORGOTTEN_FAVORITES, it) },
                recentlyAdded.takeIf { it.isNotEmpty() }?.let { SmartPlaylist(SmartPlaylistType.RECENTLY_ADDED, it) }
            )
        }

        fun computeListeningStats(
            history: List<ListeningHistoryEntry>,
            period: StatsPeriod,
            nowMs: Long = System.currentTimeMillis()
        ): ListeningStats {
            val cutoff = period.windowMs?.let { nowMs - it }
            val filtered = if (cutoff != null) {
                history.filter { it.playedAtMs >= cutoff }
            } else {
                history
            }
            if (filtered.isEmpty()) return ListeningStats(period = period)

            var totalListenedMs = 0L
            val songGroups = LinkedHashMap<Long, Pair<Song, Pair<Int, Long>>>()
            val albumAcc = LinkedHashMap<Long, TopAlbumStat>()
            val artistAcc = LinkedHashMap<Long, TopArtistStat>()

            for (entry in filtered) {
                val effectiveDuration = if (entry.listenedDurationMs > 0L) {
                    entry.listenedDurationMs
                } else {
                    entry.song.durationMs
                }
                totalListenedMs += effectiveDuration

                val existingSong = songGroups[entry.song.id]
                songGroups[entry.song.id] = if (existingSong == null) {
                    entry.song to (1 to effectiveDuration)
                } else {
                    existingSong.first to ((existingSong.second.first + 1) to (existingSong.second.second + effectiveDuration))
                }

                val existingAlbum = albumAcc[entry.song.albumId]
                albumAcc[entry.song.albumId] = if (existingAlbum == null) {
                    TopAlbumStat(
                        albumId = entry.song.albumId,
                        title = entry.song.album,
                        artist = entry.song.artist,
                        artworkUri = entry.song.albumArtUri,
                        playCount = 1,
                        listenedDurationMs = effectiveDuration
                    )
                } else {
                    existingAlbum.copy(
                        playCount = existingAlbum.playCount + 1,
                        listenedDurationMs = existingAlbum.listenedDurationMs + effectiveDuration,
                        artworkUri = existingAlbum.artworkUri ?: entry.song.albumArtUri
                    )
                }

                val existingArtist = artistAcc[entry.song.artistId]
                artistAcc[entry.song.artistId] = if (existingArtist == null) {
                    TopArtistStat(
                        artistId = entry.song.artistId,
                        name = entry.song.artist,
                        artworkUri = entry.song.albumArtUri,
                        playCount = 1,
                        listenedDurationMs = effectiveDuration
                    )
                } else {
                    existingArtist.copy(
                        playCount = existingArtist.playCount + 1,
                        listenedDurationMs = existingArtist.listenedDurationMs + effectiveDuration,
                        artworkUri = existingArtist.artworkUri ?: entry.song.albumArtUri
                    )
                }
            }

            val topSongs = songGroups.values
                .map { (song, counts) ->
                    TopSongStat(
                        song = song,
                        playCount = counts.first,
                        listenedDurationMs = counts.second
                    )
                }
                .sortedWith(compareByDescending<TopSongStat> { it.playCount }.thenByDescending { it.listenedDurationMs })
                .take(15)

            val topAlbums = albumAcc.values
                .sortedWith(compareByDescending<TopAlbumStat> { it.playCount }.thenByDescending { it.listenedDurationMs })
                .take(10)

            val topArtists = artistAcc.values
                .sortedWith(compareByDescending<TopArtistStat> { it.playCount }.thenByDescending { it.listenedDurationMs })
                .take(10)

            return ListeningStats(
                period = period,
                totalPlayCount = filtered.size,
                totalListenedMs = totalListenedMs,
                uniqueSongsCount = songGroups.size,
                topSongs = topSongs,
                topAlbums = topAlbums,
                topArtists = topArtists
            )
        }

        fun buildFolderTreeSnapshot(
            folders: List<MusicFolder>,
            currentPath: String? = null
        ): FolderTreeSnapshot {
            if (folders.isEmpty()) {
                return FolderTreeSnapshot(
                    rootPath = "/",
                    currentPath = "/",
                    parentPath = null,
                    breadcrumbs = emptyList(),
                    subfolders = emptyList(),
                    directSongs = emptyList(),
                    recursiveSongs = emptyList()
                )
            }

            fun normalizePath(raw: String): String {
                val trimmed = raw.trim().replace('\\', '/').trimEnd('/')
                return if (trimmed.isEmpty()) "/" else trimmed
            }

            val normalizedFolders = folders.map { it.copy(path = normalizePath(it.path)) }
            val commonSegments = normalizedFolders
                .map { path -> path.path.trimStart('/').split('/').filter { it.isNotEmpty() } }
                .reduce { acc, segs ->
                    acc.zip(segs).takeWhile { (a, b) -> a == b }.map { it.first }
                }

            var rootPath = if (commonSegments.isEmpty()) "/" else "/" + commonSegments.joinToString("/")
            // If all tracks live inside one single folder, step up one level so the root browser shows that folder entry
            if (normalizedFolders.size == 1 && rootPath != "/" && rootPath.contains('/')) {
                val parent = rootPath.substringBeforeLast('/')
                if (parent.isNotBlank()) rootPath = parent
            }

            val requested = currentPath?.let(::normalizePath)
            val resolvedCurrent = if (requested != null && (requested == rootPath || requested.startsWith("$rootPath/") || rootPath == "/")) {
                requested
            } else {
                rootPath
            }

            val parentPath = if (resolvedCurrent == rootPath || resolvedCurrent == "/") {
                null
            } else {
                val parent = resolvedCurrent.substringBeforeLast('/')
                if (parent.isBlank()) "/" else parent
            }

            val prefix = if (resolvedCurrent == "/") "/" else "$resolvedCurrent/"
            val childBuckets = LinkedHashMap<String, MutableList<MusicFolder>>()
            val directSongs = mutableListOf<Song>()
            val recursiveSongs = mutableListOf<Song>()

            for (folder in normalizedFolders) {
                if (folder.path == resolvedCurrent) {
                    if (!folder.isExcluded) {
                        directSongs.addAll(folder.songs)
                        recursiveSongs.addAll(folder.songs)
                    }
                } else if (folder.path.startsWith(prefix)) {
                    val remainder = folder.path.removePrefix(prefix)
                    val childSegment = remainder.substringBefore('/')
                    if (childSegment.isNotBlank()) {
                        val childPath = if (resolvedCurrent == "/") "/$childSegment" else "$resolvedCurrent/$childSegment"
                        childBuckets.getOrPut(childPath) { mutableListOf() }.add(folder)
                        if (!folder.isExcluded) {
                            recursiveSongs.addAll(folder.songs)
                        }
                    }
                }
            }

            val subfolders = childBuckets.entries.map { (childPath, bucket) ->
                val activeBucket = bucket.filter { !it.isExcluded }
                val exact = bucket.firstOrNull { it.path == childPath }
                val descendantDirs = bucket.count { it.path != childPath }
                FolderTreeNode(
                    path = childPath,
                    name = childPath.substringAfterLast('/').ifBlank { childPath },
                    songCount = activeBucket.sumOf { it.songCount },
                    subfolderCount = descendantDirs,
                    totalDurationMs = activeBucket.sumOf { it.totalDurationMs },
                    isExcluded = exact?.isExcluded == true && activeBucket.isEmpty(),
                    previewArtworkUri = activeBucket.firstNotNullOfOrNull { f -> f.songs.firstNotNullOfOrNull { it.albumArtUri } }
                )
            }.sortedWith(compareBy<FolderTreeNode> { it.isExcluded }.thenBy(String.CASE_INSENSITIVE_ORDER) { it.name })

            val breadcrumbs = buildList {
                val rootLabel = if (rootPath == "/") "Device Storage" else rootPath.substringAfterLast('/')
                add(rootPath to rootLabel)
                if (resolvedCurrent != rootPath) {
                    val rel = resolvedCurrent.removePrefix(if (rootPath == "/") "/" else "$rootPath/")
                    var running = rootPath
                    for (seg in rel.split('/').filter { it.isNotBlank() }) {
                        running = if (running == "/") "/$seg" else "$running/$seg"
                        add(running to seg)
                    }
                }
            }

            return FolderTreeSnapshot(
                rootPath = rootPath,
                currentPath = resolvedCurrent,
                parentPath = parentPath,
                breadcrumbs = breadcrumbs,
                subfolders = subfolders,
                directSongs = directSongs.sortedBy { it.title.lowercase() },
                recursiveSongs = recursiveSongs
            )
        }
    }
}
