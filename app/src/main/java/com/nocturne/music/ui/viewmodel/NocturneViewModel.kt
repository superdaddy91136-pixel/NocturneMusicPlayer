package com.nocturne.music.ui.viewmodel

import android.content.Context
import android.content.IntentSender
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import coil.ImageLoader
import com.nocturne.music.datastore.UserPreferencesRepository
import com.nocturne.music.designsystem.ArtworkAtmosphere
import com.nocturne.music.library.AudioFileWriteResult
import com.nocturne.music.library.LibraryRepository
import com.nocturne.music.lyrics.LyricsRepository
import com.nocturne.music.model.Album
import com.nocturne.music.model.AlbumSortOption
import com.nocturne.music.model.Artist
import com.nocturne.music.model.ArtistSortOption
import com.nocturne.music.model.DynamicBackgroundStyle
import com.nocturne.music.model.EqualizerState
import com.nocturne.music.model.Genre
import com.nocturne.music.model.ListeningHistoryEntry
import com.nocturne.music.model.ListeningStats
import com.nocturne.music.model.LyricsDocument
import com.nocturne.music.model.LyricsFontSize
import com.nocturne.music.model.LyricsSource
import com.nocturne.music.model.MusicFolder
import com.nocturne.music.model.PlaybackUiState
import com.nocturne.music.model.Playlist
import com.nocturne.music.model.QuickPickItem
import com.nocturne.music.model.RepeatModeState
import com.nocturne.music.model.SearchResults
import com.nocturne.music.model.SmartPlaylist
import com.nocturne.music.model.Song
import com.nocturne.music.model.SongSortOption
import com.nocturne.music.model.SortDirection
import com.nocturne.music.model.StatsPeriod
import com.nocturne.music.model.UserSettings
import com.nocturne.music.playback.PlaybackController
import com.nocturne.music.library.BackupManager
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import coil.imageLoader
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

@HiltViewModel
class NocturneViewModel @Inject constructor(
    @ApplicationContext private val appContext: Context,
    private val libraryRepository: LibraryRepository,
    private val playbackController: PlaybackController,
    private val lyricsRepository: LyricsRepository,
    private val preferencesRepository: UserPreferencesRepository,
    val artworkManager: com.nocturne.music.library.ArtworkManager,
    private val isolatedArtworkColorExtractor: com.nocturne.music.designsystem.IsolatedArtworkColorExtractor,
    private val backupManager: BackupManager
) : ViewModel() {

    val playbackState: StateFlow<PlaybackUiState> = playbackController.playbackState
    val playbackPositionMs: StateFlow<Long> = playbackController.positionMs

    val userSettings: StateFlow<UserSettings> = preferencesRepository.userSettingsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), UserSettings())

    val equalizerState: StateFlow<EqualizerState> = preferencesRepository.equalizerStateFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), EqualizerState())

    val isScanning: StateFlow<Boolean> = libraryRepository.isScanning

    val songs: StateFlow<List<Song>> = libraryRepository.songsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val albums: StateFlow<List<Album>> = libraryRepository.albumsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val artists: StateFlow<List<Artist>> = libraryRepository.artistsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val playlists: StateFlow<List<Playlist>> = libraryRepository.playlistsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val smartPlaylists: StateFlow<List<SmartPlaylist>> = libraryRepository.smartPlaylistsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val genres: StateFlow<List<Genre>> = libraryRepository.genresFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val folders: StateFlow<List<MusicFolder>> = libraryRepository.foldersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteSongs: StateFlow<List<Song>> = libraryRepository.favoriteSongsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteAlbums: StateFlow<List<Album>> = libraryRepository.favoriteAlbumsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val pinnedAlbums: StateFlow<List<Album>> = libraryRepository.albumsFlow
        .map { albums -> 
            albums.filter { it.isPinned }.sortedByDescending { it.pinnedAtMs ?: 0L }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val favoriteArtists: StateFlow<List<Artist>> = libraryRepository.favoriteArtistsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentlyPlayed: StateFlow<List<Song>> = libraryRepository.recentlyPlayedSongsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentQuickPicks: StateFlow<List<QuickPickItem>> = libraryRepository.recentQuickPicksFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentlyAdded: StateFlow<List<Song>> = libraryRepository.recentlyAddedSongsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val mostPlayed: StateFlow<List<Song>> = libraryRepository.mostPlayedSongsFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val listeningHistory: StateFlow<List<ListeningHistoryEntry>> = libraryRepository.listeningHistoryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedStatsPeriod = MutableStateFlow(StatsPeriod.THIS_WEEK)
    val selectedStatsPeriod: StateFlow<StatsPeriod> = _selectedStatsPeriod.asStateFlow()

    val listeningStats: StateFlow<ListeningStats> = combine(
        libraryRepository.fullListeningHistoryFlow,
        _selectedStatsPeriod
    ) { history, period ->
        LibraryRepository.computeListeningStats(history, period)
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5000),
        ListeningStats(period = StatsPeriod.THIS_WEEK)
    )

    val searchHistory: StateFlow<List<String>> = libraryRepository.searchHistoryFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val excludedFolders: StateFlow<List<String>> = libraryRepository.excludedFoldersFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val cachedLyricsCount: StateFlow<Int> = lyricsRepository.cachedLyricsCountFlow
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    private val _artworkAtmosphere = MutableStateFlow(ArtworkAtmosphere())
    val artworkAtmosphere: StateFlow<ArtworkAtmosphere> = _artworkAtmosphere.asStateFlow()

    private val _currentSongColor = MutableStateFlow(androidx.compose.ui.graphics.Color(0xFF141720))
    val currentSongColor: StateFlow<androidx.compose.ui.graphics.Color> = _currentSongColor.asStateFlow()

    private val _currentLyrics = MutableStateFlow(
        LyricsDocument(songId = -1L, isSynced = false, hasWordSync = false, source = LyricsSource.NONE)
    )
    val currentLyrics: StateFlow<LyricsDocument> = _currentLyrics.asStateFlow()

    private val _isLoadingLyrics = MutableStateFlow(false)
    val isLoadingLyrics: StateFlow<Boolean> = _isLoadingLyrics.asStateFlow()

    private val _searchQuery = MutableStateFlow("")
    val searchQuery: StateFlow<String> = _searchQuery.asStateFlow()

    val searchResults: StateFlow<SearchResults> = combine(
        combine(
            _searchQuery.debounce(120L),
            songs,
            albums,
            artists,
            playlists
        ) { query, allSongs, allAlbums, allArtists, allPlaylists ->
            SearchInputs(query, allSongs, allAlbums, allArtists, allPlaylists)
        },
        genres
    ) { inputs, allGenres ->
        libraryRepository.searchLibrary(
            query = inputs.query,
            songs = inputs.songs,
            albums = inputs.albums,
            artists = inputs.artists,
            playlists = inputs.playlists,
            genres = allGenres
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SearchResults())

    private data class SearchInputs(
        val query: String,
        val songs: List<Song>,
        val albums: List<Album>,
        val artists: List<Artist>,
        val playlists: List<Playlist>
    )

    private val _statusMessage = MutableStateFlow<String?>(null)
    val statusMessage: StateFlow<String?> = _statusMessage.asStateFlow()

    private val _pendingWritePermissionSender = MutableStateFlow<IntentSender?>(null)
    val pendingWritePermissionSender: StateFlow<IntentSender?> = _pendingWritePermissionSender.asStateFlow()

    private var pendingWriteRetryAction: (suspend () -> Unit)? = null

    init {
        observeCurrentTrackChanges()
        observeUserSettingsForAppIcon()
        observePlaybackErrors()
    }

    private fun observePlaybackErrors() {
        viewModelScope.launch {
            playbackController.playbackError.collectLatest { err ->
                if (err != null) {
                    postStatusMessage(err)
                    playbackController.clearPlaybackError()
                }
            }
        }
    }

    private fun observeUserSettingsForAppIcon() {
        viewModelScope.launch {
            preferencesRepository.userSettingsFlow
                .map { it.selectedAppIconId }
                .distinctUntilChanged()
                .collectLatest { iconId ->
                    val option = com.nocturne.music.model.AppIconOption.fromId(iconId)
                    withContext(Dispatchers.IO) {
                        com.nocturne.music.util.AppIconManager.setAppIcon(appContext, option)
                    }
                }
        }
    }

    private fun observeCurrentTrackChanges() {
        viewModelScope.launch {
            playbackState
                .map { it.currentSong }
                .distinctUntilChanged { old, new ->
                    old?.id == new?.id &&
                        old?.albumArtUri == new?.albumArtUri &&
                        old?.customArtworkUpdatedAtMs == new?.customArtworkUpdatedAtMs
                }
                .collectLatest { song ->
                    val themePair = isolatedArtworkColorExtractor.getArtworkTheme(song)
                    _currentSongColor.value = themePair.first
                    _artworkAtmosphere.value = themePair.second

                    if (song == null) {
                        _currentLyrics.value = LyricsDocument(
                            songId = -1L,
                            isSynced = false,
                            hasWordSync = false,
                            source = LyricsSource.NONE
                        )
                        _isLoadingLyrics.value = false
                    } else {
                        _isLoadingLyrics.value = true
                        try {
                            _currentLyrics.value = lyricsRepository.loadLyricsForSong(song)
                        } finally {
                            _isLoadingLyrics.value = false
                        }
                    }
                }
        }
    }

    fun scanMediaLibrary() {
        viewModelScope.launch {
            var scanSucceeded = false
            try {
                val count = libraryRepository.refreshLibraryFromMediaStore()
                playbackController.restorePreviousSessionIfNeeded()
                scanSucceeded = true
                if (count > 0) {
                    postStatusMessage("Indexed $count audio tracks")
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (e: Exception) {
                e.printStackTrace()
                postStatusMessage("Error scanning library")
            } finally {
                if (scanSucceeded && !userSettings.value.hasCompletedInitialScan) {
                    preferencesRepository.setHasCompletedInitialScan(true)
                }
            }
        }
    }

    fun postStatusMessage(msg: String?) {
        _statusMessage.value = msg
    }

    // Playback Controls
    fun playExternalUri(uri: Uri) {
        viewModelScope.launch {
            val uriStr = uri.toString()
            val matched = songs.value.firstOrNull { it.contentUri == uriStr || it.filePath == uri.path }
            if (matched != null) {
                playSong(matched)
                return@launch
            }
            val transient = withContext(Dispatchers.IO) {
                var title = uri.lastPathSegment?.substringAfterLast('/')?.substringBeforeLast('.') ?: "Audio Track"
                var artist = "External Audio"
                var album = "External"
                var durationMs = 0L
                val retriever = android.media.MediaMetadataRetriever()
                try {
                    retriever.setDataSource(appContext, uri)
                    retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_TITLE)
                        ?.takeIf { it.isNotBlank() }?.let { title = it }
                    retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ARTIST)
                        ?.takeIf { it.isNotBlank() }?.let { artist = it }
                    retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_ALBUM)
                        ?.takeIf { it.isNotBlank() }?.let { album = it }
                    durationMs = retriever.extractMetadata(android.media.MediaMetadataRetriever.METADATA_KEY_DURATION)
                        ?.toLongOrNull() ?: 0L
                } catch (_: Throwable) {
                } finally {
                    runCatching { retriever.release() }
                }
                Song(
                    id = -kotlin.math.abs(uriStr.hashCode().toLong()).coerceAtMost(-1L),
                    title = title,
                    artist = artist,
                    artistId = -1L,
                    album = album,
                    albumId = -1L,
                    durationMs = durationMs,
                    filePath = uri.path.orEmpty(),
                    folderPath = "",
                    folderName = "External",
                    contentUri = uriStr,
                    albumArtUri = uriStr
                )
            }
            playbackController.playSongs(listOf(transient), 0, shuffle = false)
        }
    }

    fun playSongs(songList: List<Song>, startIndex: Int = 0, shuffle: Boolean = false) {
        playbackController.playSongs(songList, startIndex, shuffle)
    }

    fun playSong(song: Song, contextQueue: List<Song> = songs.value) {
        val list = if (contextQueue.isNotEmpty()) contextQueue else listOf(song)
        val idx = list.indexOfFirst { it.id == song.id }.coerceAtLeast(0)
        playbackController.playSongs(list, idx, shuffle = false)
    }

    fun shuffleAllSongs() {
        val all = songs.value
        if (all.isNotEmpty()) {
            val randomStart = all.indices.random()
            playbackController.playSongs(all, randomStart, shuffle = true)
        }
    }

    fun togglePlayPause() = playbackController.togglePlayPause()
    fun seekTo(positionMs: Long) = playbackController.seekTo(positionMs)
    fun skipToNext() = playbackController.skipToNext()
    fun skipToPrevious() = playbackController.skipToPrevious()
    fun toggleShuffle() = playbackController.toggleShuffle()
    fun cycleRepeatMode() = playbackController.cycleRepeatMode()
    fun setPlaybackMode(shuffle: Boolean, repeatMode: RepeatModeState) = playbackController.setPlaybackMode(shuffle, repeatMode)
    fun selectQueueItem(index: Int) = playbackController.selectQueueItem(index)

    fun playNext(song: Song) {
        playbackController.playNext(song)
        postStatusMessage("Playing next: ${song.title}")
    }

    fun addToQueue(song: Song) {
        playbackController.addToQueue(song)
        postStatusMessage("Added to queue: ${song.title}")
    }

    fun playSongsNext(songs: List<Song>) {
        if (songs.isEmpty()) return
        playbackController.playAllNext(songs)
        postStatusMessage("Queued ${songs.size} tracks next")
    }

    fun addSongsToQueue(songs: List<Song>) {
        if (songs.isEmpty()) return
        playbackController.addAllToQueue(songs)
        postStatusMessage("Added ${songs.size} tracks to queue")
    }

    fun toggleAbLoopPoint() {
        val status = playbackController.toggleAbLoopPoint()
        postStatusMessage(status)
    }

    fun clearAbLoop() {
        playbackController.clearAbLoop()
        postStatusMessage("A–B loop cleared")
    }

    fun setStatsPeriod(period: StatsPeriod) {
        _selectedStatsPeriod.value = period
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) = playbackController.moveQueueItem(fromIndex, toIndex)
    fun removeQueueItem(index: Int) = playbackController.removeQueueItem(index)

    fun setPlaybackSpeedAndPitch(speed: Float, pitch: Float) {
        playbackController.setPlaybackSpeedAndPitch(speed, pitch)
    }

    fun startSleepTimer(minutes: Int, stopAtEndOfTrack: Boolean, fadeOut: Boolean) {
        playbackController.startSleepTimer(minutes, stopAtEndOfTrack, fadeOut)
        val label = if (stopAtEndOfTrack && minutes <= 0) "End of track" else "$minutes min"
        postStatusMessage("Sleep timer set ($label)")
    }

    fun cancelSleepTimer() {
        playbackController.cancelSleepTimer()
        postStatusMessage("Sleep timer cancelled")
    }

    // Favorites & Metadata
    fun toggleSongFavorite(song: Song) {
        viewModelScope.launch {
            val isNowFav = libraryRepository.toggleSongFavorite(song.id)
            playbackController.refreshCurrentSongFavoriteState(song.id, isNowFav)
        }
    }

    fun toggleAlbumFavorite(album: Album) {
        viewModelScope.launch {
            libraryRepository.toggleAlbumFavorite(album.id, album.isFavorite)
        }
    }

    fun toggleAlbumPinned(album: Album) {
        viewModelScope.launch {
            libraryRepository.toggleAlbumPinned(album.id, album.isPinned)
        }
    }

    fun toggleArtistFavorite(artist: Artist) {
        viewModelScope.launch {
            libraryRepository.toggleArtistFavorite(artist.id, artist.isFavorite)
        }
    }

    fun updateSongMetadata(
        songId: Long,
        title: String,
        artist: String,
        album: String,
        genre: String,
        year: Int?,
        writeToFile: Boolean = false
    ) {
        viewModelScope.launch {
            when (val res = libraryRepository.updateSongMetadata(songId, title, artist, album, genre, year, writeToFile)) {
                is AudioFileWriteResult.Success -> {
                    postStatusMessage(if (writeToFile) "Metadata updated & written to audio file" else "Metadata updated")
                }
                is AudioFileWriteResult.RequiresWritePermission -> {
                    pendingWriteRetryAction = {
                        updateSongMetadata(songId, title, artist, album, genre, year, writeToFile = true)
                    }
                    _pendingWritePermissionSender.value = res.intentSender
                    postStatusMessage("Metadata saved in app — approve permission to write file tags")
                }
                is AudioFileWriteResult.Failure -> {
                    postStatusMessage("Saved in app only: ${res.reason}")
                }
            }
        }
    }

    fun updateCustomArtwork(song: Song, bitmap: android.graphics.Bitmap, embedInFile: Boolean, applyToAlbum: Boolean) {
        viewModelScope.launch {
            val appSidePath = artworkManager.saveCroppedArtworkToAppStorage(song.id, bitmap)

            val targetSongs = if (applyToAlbum) {
                albums.value.find { it.id == song.albumId }?.songs ?: listOf(song)
            } else {
                listOf(song)
            }

            var writeFailed = false
            var pendingSender: IntentSender? = null
            targetSongs.forEach { targetSong ->
                libraryRepository.setCustomArtwork(targetSong.id, appSidePath)
                if (embedInFile) {
                    when (val res = artworkManager.writeArtworkToAudioFile(targetSong.filePath, targetSong.contentUri, bitmap)) {
                        is AudioFileWriteResult.Success -> Unit
                        is AudioFileWriteResult.RequiresWritePermission -> {
                            if (pendingSender == null) pendingSender = res.intentSender
                        }
                        is AudioFileWriteResult.Failure -> {
                            writeFailed = true
                        }
                    }
                }
            }

            clearArtworkCacheInternal()
            val sender = pendingSender
            if (sender != null) {
                pendingWriteRetryAction = {
                    var failed = false
                    targetSongs.forEach { targetSong ->
                        val res = artworkManager.writeArtworkToAudioFile(targetSong.filePath, targetSong.contentUri, bitmap)
                        if (res !is AudioFileWriteResult.Success) failed = true
                    }
                    clearArtworkCacheInternal()
                    postStatusMessage(if (failed) "Couldn't write all files, saved in app" else "Artwork embedded into file")
                }
                _pendingWritePermissionSender.value = sender
                postStatusMessage("Saved in app — approve permission to embed artwork")
            } else {
                postStatusMessage(
                    if (writeFailed) "Couldn't write to file, saved in app only" else "Artwork updated"
                )
            }
        }
    }

    fun onWritePermissionResult(granted: Boolean) {
        _pendingWritePermissionSender.value = null
        val retry = pendingWriteRetryAction
        pendingWriteRetryAction = null
        if (granted && retry != null) {
            viewModelScope.launch { retry() }
        } else if (!granted && retry != null) {
            postStatusMessage("Write permission declined — kept changes inside Nocturne only")
        }
    }

    fun removeCustomArtwork(song: Song, applyToAlbum: Boolean) {
        viewModelScope.launch {
            val targetSongs = if (applyToAlbum) {
                albums.value.find { it.id == song.albumId }?.songs ?: listOf(song)
            } else {
                listOf(song)
            }
            targetSongs.forEach { targetSong ->
                libraryRepository.removeCustomArtwork(targetSong.id)
                artworkManager.deleteSavedArtworkFilesForSong(targetSong.id)
            }
            clearArtworkCacheInternal()
            postStatusMessage("Custom artwork removed")
        }
    }

    // Playlists
    fun createPlaylist(name: String, description: String = "", initialSongIds: List<Long> = emptyList()) {
        viewModelScope.launch {
            libraryRepository.createPlaylist(name, description, initialSongIds)
            postStatusMessage("Created playlist \"$name\"")
        }
    }

    fun renamePlaylist(playlistId: Long, name: String, description: String) {
        viewModelScope.launch {
            libraryRepository.renamePlaylist(playlistId, name, description)
            postStatusMessage("Updated playlist \"$name\"")
        }
    }

    fun deletePlaylist(playlist: Playlist) {
        viewModelScope.launch {
            libraryRepository.deletePlaylist(playlist.id)
            postStatusMessage("Deleted playlist \"${playlist.name}\"")
        }
    }

    fun addSongToPlaylist(playlist: Playlist, song: Song) {
        viewModelScope.launch {
            libraryRepository.addSongToPlaylist(playlist.id, song.id)
            postStatusMessage("Added to ${playlist.name}")
        }
    }

    fun addSongsToPlaylist(playlist: Playlist, selectedSongs: List<Song>) {
        if (selectedSongs.isEmpty()) return
        viewModelScope.launch {
            val added = libraryRepository.addSongsToPlaylist(playlist.id, selectedSongs.map { it.id })
            postStatusMessage("Added $added tracks to ${playlist.name}")
        }
    }

    fun markSongsFavorite(selectedSongs: List<Song>) {
        if (selectedSongs.isEmpty()) return
        viewModelScope.launch {
            libraryRepository.markSongsFavorite(selectedSongs.map { it.id })
            selectedSongs.forEach { playbackController.refreshCurrentSongFavoriteState(it.id, true) }
            postStatusMessage("Marked ${selectedSongs.size} tracks as favorite")
        }
    }

    fun exportLyricsToUri(targetUri: Uri) {
        val song = playbackState.value.currentSong ?: return
        val doc = currentLyrics.value
        viewModelScope.launch {
            val ok = lyricsRepository.exportLrcToUri(song, doc, targetUri)
            postStatusMessage(if (ok) "Exported .LRC for ${song.title}" else "Failed to export .LRC file")
        }
    }

    fun removeSongFromPlaylist(playlistId: Long, songId: Long) {
        viewModelScope.launch {
            libraryRepository.removeSongFromPlaylist(playlistId, songId)
        }
    }

    // Search
    fun updateSearchQuery(query: String) {
        _searchQuery.value = query
    }

    fun commitSearchQueryToHistory(query: String) {
        viewModelScope.launch {
            libraryRepository.saveSearchQuery(query)
        }
    }

    fun removeSearchHistoryItem(query: String) {
        viewModelScope.launch {
            libraryRepository.deleteSearchQuery(query)
        }
    }

    fun clearSearchHistory() {
        viewModelScope.launch {
            libraryRepository.clearSearchHistory()
        }
    }

    // Lyrics
    fun importLrcFile(uri: Uri) {
        val song = playbackState.value.currentSong ?: return
        viewModelScope.launch {
            _isLoadingLyrics.value = true
            try {
                val doc = lyricsRepository.importLrcFromUri(song.id, uri)
                if (playbackState.value.currentSong?.id == song.id) {
                    _currentLyrics.value = doc
                    postStatusMessage(if (doc.lines.isNotEmpty()) "Imported .LRC lyrics" else "Could not parse LRC file")
                }
            } finally {
                _isLoadingLyrics.value = false
            }
        }
    }

    fun saveManualLyrics(rawLrcText: String) {
        val song = playbackState.value.currentSong ?: return
        viewModelScope.launch {
            _isLoadingLyrics.value = true
            try {
                val doc = lyricsRepository.saveManualLyricsText(song.id, rawLrcText)
                if (playbackState.value.currentSong?.id == song.id) {
                    _currentLyrics.value = doc
                    postStatusMessage("Saved lyrics for ${song.title}")
                }
            } finally {
                _isLoadingLyrics.value = false
            }
        }
    }

    fun fetchOnlineLyricsForCurrentSong() {
        val song = playbackState.value.currentSong ?: return
        viewModelScope.launch {
            _isLoadingLyrics.value = true
            try {
                val doc = lyricsRepository.fetchOnlineLyricsAndCache(song)
                if (playbackState.value.currentSong?.id == song.id) {
                    _currentLyrics.value = doc
                    if (doc.source == LyricsSource.NONE) {
                        postStatusMessage("No online lyrics found or device is offline")
                    } else {
                        postStatusMessage("Cached lyrics for offline playback")
                    }
                }
            } finally {
                _isLoadingLyrics.value = false
            }
        }
    }

    fun adjustLyricsOffset(deltaMs: Long) {
        val song = playbackState.value.currentSong ?: return
        viewModelScope.launch {
            lyricsRepository.adjustLyricsOffset(song.id, deltaMs)?.let { updated ->
                if (playbackState.value.currentSong?.id == song.id) {
                    _currentLyrics.value = updated
                }
            }
        }
    }

    // Equalizer & Settings
    fun updateEqualizer(
        enabled: Boolean,
        presetName: String,
        bandLevelsMb: List<Int>,
        bassBoost: Int,
        virtualizer: Int,
        loudnessMb: Int
    ) {
        viewModelScope.launch {
            preferencesRepository.updateEqualizer(
                enabled = enabled,
                presetName = presetName,
                bandLevelsMb = bandLevelsMb,
                bassBoost = bassBoost,
                virtualizer = virtualizer,
                loudnessMb = loudnessMb
            )
        }
    }

    fun setSongSort(option: SongSortOption, direction: SortDirection) {
        viewModelScope.launch { preferencesRepository.setSongSort(option, direction) }
    }

    fun setAlbumSort(option: AlbumSortOption) {
        viewModelScope.launch { preferencesRepository.setAlbumSort(option) }
    }

    fun setArtistSort(option: ArtistSortOption) {
        viewModelScope.launch { preferencesRepository.setArtistSort(option) }
    }

    fun updateProfile(name: String, pictureUri: String?) {
        viewModelScope.launch {
            preferencesRepository.setProfileInfo(name, pictureUri)
        }
    }

    fun setAppIcon(iconOption: com.nocturne.music.model.AppIconOption) {
        viewModelScope.launch {
            val applied = withContext(Dispatchers.IO) {
                com.nocturne.music.util.AppIconManager.setAppIcon(appContext, iconOption)
            }
            if (applied) {
                preferencesRepository.setSelectedAppIcon(iconOption.id)
                postStatusMessage("App icon set to ${iconOption.title}")
            } else {
                postStatusMessage("App icon change is not supported on this launcher")
            }
        }
    }

    fun exportBackup() {
        viewModelScope.launch {
            try {
                postStatusMessage("Preparing backup...")
                val json = backupManager.createBackupJson()
                val exported = withContext(Dispatchers.IO) {
                    if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.Q) {
                        val contentValues = android.content.ContentValues().apply {
                            put(android.provider.MediaStore.Downloads.DISPLAY_NAME, "Nocturne_Backup_${System.currentTimeMillis()}.json")
                            put(android.provider.MediaStore.Downloads.MIME_TYPE, "application/json")
                        }
                        val uri = appContext.contentResolver.insert(android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI, contentValues)
                        if (uri != null) {
                            appContext.contentResolver.openOutputStream(uri)?.use { out ->
                                out.write(json.toByteArray())
                            }
                            true
                        } else {
                            false
                        }
                    } else {
                        val downloadsDir = android.os.Environment.getExternalStoragePublicDirectory(android.os.Environment.DIRECTORY_DOWNLOADS)
                        downloadsDir.mkdirs()
                        val file = java.io.File(downloadsDir, "Nocturne_Backup_${System.currentTimeMillis()}.json")
                        file.writeText(json)
                        true
                    }
                }
                postStatusMessage(if (exported) "Exported backup to Downloads folder" else "Failed to export backup")
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                postStatusMessage("Error during export")
            }
        }
    }

    fun importBackup(uri: android.net.Uri) {
        viewModelScope.launch {
            try {
                postStatusMessage("Restoring backup...")
                val success = backupManager.restoreBackup(uri)
                if (success) {
                    postStatusMessage("Restored backup successfully")
                } else {
                    postStatusMessage("Failed to restore backup")
                }
            } catch (e: Exception) {
                postStatusMessage("Error during restore")
            }
        }
    }

    fun setGaplessPlayback(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setGaplessPlayback(enabled) }
    }

    fun setCrossfadeDurationSec(seconds: Int) {
        viewModelScope.launch { preferencesRepository.setCrossfadeDurationSec(seconds) }
    }

    fun setIsLibraryGridView(isGrid: Boolean) {
        viewModelScope.launch { preferencesRepository.setIsLibraryGridView(isGrid) }
    }

    fun setIsLibraryLandingGridView(isGrid: Boolean) {
        viewModelScope.launch { preferencesRepository.setIsLibraryLandingGridView(isGrid) }
    }

    fun setVolumeNormalization(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setVolumeNormalization(enabled) }
    }

    fun setNormalizationPreampDb(db: Float) {
        viewModelScope.launch { preferencesRepository.setNormalizationPreampDb(db) }
    }

    fun setResumeOnBluetooth(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setResumeOnBluetooth(enabled) }
    }

    fun setPauseOnZeroVolume(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setPauseOnZeroVolume(enabled) }
    }

    fun setRememberPlaybackPosition(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setRememberPlaybackPosition(enabled) }
    }

    fun setAutoFetchOnlineLyrics(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setAutoFetchOnlineLyrics(enabled) }
    }

    fun setPreferEmbeddedLyrics(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setPreferEmbeddedLyrics(enabled) }
    }

    fun setWordLevelKaraoke(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setWordLevelKaraoke(enabled) }
    }

    fun setKeepScreenOnLyrics(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setKeepScreenOnLyrics(enabled) }
    }

    fun setLyricsFontSize(size: LyricsFontSize) {
        viewModelScope.launch { preferencesRepository.setLyricsFontSize(size) }
    }

    fun setDynamicBackgroundStyle(style: DynamicBackgroundStyle) {
        viewModelScope.launch { preferencesRepository.setDynamicBackgroundStyle(style) }
    }

    fun setHighQualityArtwork(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setHighQualityArtwork(enabled) }
    }

    fun setSmoothArtworkTransitions(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setSmoothArtworkTransitions(enabled) }
    }

    fun setReducedMotion(enabled: Boolean) {
        viewModelScope.launch { preferencesRepository.setReducedMotion(enabled) }
    }

    fun setMinimumTrackDurationSec(seconds: Int) {
        viewModelScope.launch {
            preferencesRepository.setMinimumTrackDurationSec(seconds)
            libraryRepository.refreshLibraryFromMediaStore()
        }
    }

    fun setIgnoreRingtoneFolders(ignore: Boolean) {
        viewModelScope.launch {
            preferencesRepository.setIgnoreRingtoneFolders(ignore)
            libraryRepository.refreshLibraryFromMediaStore()
        }
    }

    fun excludeFolder(path: String) {
        viewModelScope.launch {
            libraryRepository.excludeFolder(path)
            postStatusMessage("Excluded folder from library")
        }
    }

    fun includeFolder(path: String) {
        viewModelScope.launch {
            libraryRepository.includeFolder(path)
            postStatusMessage("Restored folder to library")
        }
    }

    fun clearPlayHistory() {
        viewModelScope.launch {
            libraryRepository.clearPlayHistory()
            postStatusMessage("Cleared listening history")
        }
    }

    fun clearLyricsCache() {
        viewModelScope.launch {
            lyricsRepository.clearAllCachedLyrics()
            _currentLyrics.value = LyricsDocument(
                songId = playbackState.value.currentSong?.id ?: -1L,
                isSynced = false,
                hasWordSync = false,
                source = LyricsSource.NONE
            )
            postStatusMessage("Cleared offline lyrics cache")
        }
    }

    private suspend fun clearArtworkCacheInternal() {
        withContext(Dispatchers.IO) {
            val loader = appContext.imageLoader
            loader.memoryCache?.clear()
            loader.diskCache?.clear()
            isolatedArtworkColorExtractor.clearCache()
        }
    }

    fun clearArtworkCache() {
        viewModelScope.launch {
            clearArtworkCacheInternal()
            postStatusMessage("Cleared artwork memory and disk cache")
        }
    }
}
