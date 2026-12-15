package com.nocturne.music.playback

import android.content.ComponentName
import android.content.Context
import android.media.MediaMetadataRetriever
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.nocturne.music.datastore.UserPreferencesRepository
import com.nocturne.music.library.LibraryRepository
import com.nocturne.music.model.PlaybackUiState
import com.nocturne.music.model.RepeatModeState
import com.nocturne.music.model.SleepTimerState
import com.nocturne.music.model.Song
import com.nocturne.music.model.UserSettings
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.guava.await
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class PlaybackController @Inject constructor(
    @ApplicationContext private val context: Context,
    private val libraryRepository: LibraryRepository,
    private val preferencesRepository: UserPreferencesRepository,
    private val audioEffectsController: AudioEffectsController
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val queueManager = QueueManager()
    private val restoreMutex = Mutex()

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var mediaController: MediaController? = null
    private var isConnecting: Boolean = false

    private var progressPollingJob: Job? = null
    private var sleepTimerJob: Job? = null
    private var saveSessionJob: Job? = null
    private var latestSettings: UserSettings = UserSettings()
    private var hasRestoredSession: Boolean = false
    private var lastRecordedPlaySongId: Long = -1L
    private var activePlayHistoryId: Long = -1L
    private var activeAccumulatedListenMs: Long = 0L
    private var lastListenTickWallMs: Long = 0L
    private var lastSeekAtMs: Long = 0L

    private val _playbackState = MutableStateFlow(PlaybackUiState())
    val playbackState: StateFlow<PlaybackUiState> = _playbackState.asStateFlow()

    private val _positionMs = MutableStateFlow(0L)
    val positionMs: StateFlow<Long> = _positionMs.asStateFlow()

    private val _playbackError = MutableStateFlow<String?>(null)
    val playbackError: StateFlow<String?> = _playbackError.asStateFlow()

    init {
        connectToService()
        observeSettingsAndEqualizer()
    }

    fun clearPlaybackError() {
        _playbackError.value = null
    }

    private fun connectToService() {
        if (mediaController != null || isConnecting) return
        isConnecting = true
        scope.launch {
            try {
                val sessionToken = SessionToken(
                    context,
                    ComponentName(context, PlaybackService::class.java)
                )
                val future = MediaController.Builder(context, sessionToken).buildAsync()
                controllerFuture = future
                val controller = future.await()
                mediaController = controller
                attachPlayerListener(controller)
                restorePreviousSessionIfNeeded()
            } catch (_: Throwable) {
                mediaController = null
            } finally {
                isConnecting = false
            }
        }
    }

    private fun observeSettingsAndEqualizer() {
        scope.launch {
            preferencesRepository.userSettingsFlow.collectLatest { settings ->
                latestSettings = settings
                val currentSong = _playbackState.value.currentSong
                audioEffectsController.configureVolumeNormalization(
                    enabled = settings.volumeNormalization,
                    preampDb = settings.normalizationPreampDb,
                    currentTrackReplayGainDb = currentSong?.replayGainDb ?: 0f
                )
            }
        }

        scope.launch {
            audioEffectsController.boundSessionId.collectLatest { sessionId ->
                _playbackState.update { it.copy(audioSessionId = sessionId) }
            }
        }

        scope.launch {
            preferencesRepository.equalizerStateFlow.collectLatest { eqState ->
                audioEffectsController.applyEqualizerState(eqState)
                _playbackState.update { it.copy(equalizerState = eqState) }
            }
        }
    }

    private fun attachPlayerListener(controller: MediaController) {
        controller.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (!isPlaying) {
                    flushActiveListeningDuration(forceWrite = true)
                    if (!_playbackState.value.sleepTimer.isActive) {
                        controller.volume = 1.0f
                    }
                } else {
                    lastListenTickWallMs = System.currentTimeMillis()
                }
                val pos = controller.currentPosition.coerceAtLeast(0L)
                _positionMs.value = pos
                _playbackState.update {
                    it.copy(
                        isPlaying = isPlaying,
                        isCrossfading = if (isPlaying) it.isCrossfading else false,
                        positionMs = pos,
                        durationMs = controller.duration.takeIf { d -> d > 0 } ?: it.currentSong?.durationMs ?: 0L
                    )
                }
                if (isPlaying) {
                    startProgressPolling()
                } else {
                    stopProgressPolling()
                    persistSessionAsync()
                }
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val buffering = playbackState == Player.STATE_BUFFERING
                _playbackState.update {
                    it.copy(
                        isBuffering = buffering,
                        durationMs = controller.duration.takeIf { d -> d > 0 } ?: it.currentSong?.durationMs ?: 0L
                    )
                }
                if (playbackState == Player.STATE_ENDED) {
                    if (_playbackState.value.sleepTimer.stopAtEndOfTrack && _playbackState.value.sleepTimer.isActive) {
                        cancelSleepTimer()
                        pause()
                    }
                }
            }

            override fun onRepeatModeChanged(repeatMode: Int) {
                val mapped = when (repeatMode) {
                    Player.REPEAT_MODE_ALL -> RepeatModeState.ALL
                    Player.REPEAT_MODE_ONE -> RepeatModeState.ONE
                    else -> RepeatModeState.OFF
                }
                if (queueManager.repeatMode != mapped) {
                    queueManager.setRepeatMode(mapped)
                    _playbackState.update { it.copy(repeatMode = mapped) }
                    persistSessionAsync()
                }
            }

            override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {
                if (shuffleModeEnabled) {
                    // Keep Media3's internal shuffle disabled; QueueManager owns shuffle order.
                    controller.shuffleModeEnabled = false
                    if (!queueManager.shuffleEnabled) {
                        toggleShuffle()
                    }
                }
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                val newIndex = controller.currentMediaItemIndex
                if (newIndex in queueManager.currentQueue.indices) {
                    val song = queueManager.selectIndex(newIndex)
                    val sleep = _playbackState.value.sleepTimer
                    if (sleep.isActive && sleep.stopAtEndOfTrack &&
                        (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO ||
                            reason == Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT)
                    ) {
                        cancelSleepTimer()
                        controller.pause()
                    }
                    val previousSongId = _playbackState.value.currentSong?.id
                    val songChanged = song != null && song.id != previousSongId
                    if (songChanged) {
                        flushActiveListeningDuration(forceWrite = true)
                    }
                    val pos = controller.currentPosition.coerceAtLeast(0L)
                    _positionMs.value = pos
                    _playbackState.update {
                        it.copy(
                            currentSong = song,
                            currentQueueIndex = newIndex,
                            positionMs = pos,
                            durationMs = song?.durationMs ?: controller.duration.coerceAtLeast(0L),
                            abLoopStartMs = if (songChanged) null else it.abLoopStartMs,
                            abLoopEndMs = if (songChanged) null else it.abLoopEndMs
                        )
                    }
                    if (song != null && song.id != lastRecordedPlaySongId) {
                        lastRecordedPlaySongId = song.id
                        activeAccumulatedListenMs = 0L
                        lastListenTickWallMs = System.currentTimeMillis()
                        scope.launch {
                            val historyId = libraryRepository.recordSongPlayed(song.id, 0L)
                            if (lastRecordedPlaySongId == song.id) {
                                activePlayHistoryId = historyId
                            }
                            libraryRepository.enrichSongAudioSpecs(song)
                        }
                        audioEffectsController.configureVolumeNormalization(
                            enabled = latestSettings.volumeNormalization,
                            preampDb = latestSettings.normalizationPreampDb,
                            currentTrackReplayGainDb = song.replayGainDb
                        )
                    }
                    if (song != null) {
                        updateActiveItemArtworkAsync(song)
                    }
                    persistSessionAsync()
                }
            }

            override fun onPlayerError(error: androidx.media3.common.PlaybackException) {
                controller.volume = 1.0f
                _playbackState.update { it.copy(isPlaying = false, isBuffering = false, isCrossfading = false) }
                stopProgressPolling()
                _playbackError.value = "Could not play track: ${error.errorCodeName}"
            }
        })
    }

    suspend fun restorePreviousSessionIfNeeded() = restoreMutex.withLock {
        val controller = mediaController
        if (hasRestoredSession && (controller == null || controller.mediaItemCount > 0)) return@withLock

        val saved = preferencesRepository.getPersistedPlaybackSession()
        val currentSettings = preferencesRepository.userSettingsFlow.first()
        latestSettings = currentSettings

        if (queueManager.currentQueue.isEmpty()) {
            queueManager.setShuffle(saved.shuffleEnabled)
            queueManager.setRepeatMode(saved.repeatMode)
            _playbackState.update {
                it.copy(
                    shuffleEnabled = queueManager.shuffleEnabled,
                    repeatMode = queueManager.repeatMode,
                    playbackSpeed = saved.playbackSpeed,
                    playbackPitch = saved.playbackPitch
                )
            }
        }

        if (controller != null) {
            controller.repeatMode = queueManager.repeatMode.toMedia3RepeatMode()
            controller.playbackParameters = PlaybackParameters(
                _playbackState.value.playbackSpeed,
                _playbackState.value.playbackPitch
            )
        }

        if (queueManager.currentQueue.isEmpty()) {
            if (saved.queueSongIds.isEmpty()) return@withLock
            val songs = libraryRepository.getSongsByIdsOrdered(saved.queueSongIds)
            if (songs.isEmpty()) return@withLock

            val savedTargetId = saved.queueSongIds.getOrNull(saved.currentIndex)
            val resolvedIndex = savedTargetId?.let { id -> songs.indexOfFirst { it.id == id } }
                ?.takeIf { it >= 0 }
                ?: saved.currentIndex.coerceIn(0, songs.lastIndex)
            queueManager.restoreQueue(songs, resolvedIndex, shuffle = saved.shuffleEnabled)
        }

        val currentSong = queueManager.currentSong
        val restoredPos = if (currentSettings.rememberPlaybackPosition) saved.positionMs else 0L
        _positionMs.value = restoredPos

        _playbackState.update {
            it.copy(
                currentSong = currentSong,
                queue = queueManager.currentQueue,
                currentQueueIndex = queueManager.currentIndex,
                positionMs = restoredPos,
                durationMs = currentSong?.durationMs ?: 0L
            )
        }

        if (controller != null && queueManager.currentQueue.isNotEmpty()) {
            hasRestoredSession = true
            if (controller.mediaItemCount == 0) {
                val mediaItems = queueManager.currentQueue.map { it.toMediaItem() }
                controller.setMediaItems(mediaItems, queueManager.currentIndex.coerceAtLeast(0), restoredPos)
                controller.prepare()
            }
            if (_playbackState.value.isPlaying) {
                controller.play()
            }
            queueManager.currentSong?.let { updateActiveItemArtworkAsync(it) }
        }
    }

    fun playSongs(songs: List<Song>, startIndex: Int = 0, shuffle: Boolean = false) {
        if (songs.isEmpty()) return
        flushActiveListeningDuration(forceWrite = true)
        val effectiveShuffle = if (shuffle) true else queueManager.shuffleEnabled
        queueManager.setQueue(songs, startIndex, shuffle = effectiveShuffle)
        val activeSongs = queueManager.currentQueue
        val activeIndex = queueManager.currentIndex
        val current = queueManager.currentSong ?: return
        hasRestoredSession = true
        _positionMs.value = 0L

        _playbackState.update {
            it.copy(
                currentSong = current,
                queue = activeSongs,
                currentQueueIndex = activeIndex,
                isPlaying = mediaController != null,
                positionMs = 0L,
                durationMs = current.durationMs,
                shuffleEnabled = queueManager.shuffleEnabled,
                abLoopStartMs = null,
                abLoopEndMs = null
            )
        }

        lastRecordedPlaySongId = current.id
        activeAccumulatedListenMs = 0L
        lastListenTickWallMs = System.currentTimeMillis()
        audioEffectsController.configureVolumeNormalization(
            enabled = latestSettings.volumeNormalization,
            preampDb = latestSettings.normalizationPreampDb,
            currentTrackReplayGainDb = current.replayGainDb
        )
        scope.launch {
            val historyId = libraryRepository.recordSongPlayed(current.id, 0L)
            if (lastRecordedPlaySongId == current.id) {
                activePlayHistoryId = historyId
            }
            libraryRepository.enrichSongAudioSpecs(current)
        }

        val controller = mediaController
        if (controller == null) {
            _playbackState.update { it.copy(isPlaying = true) }
            connectToService()
            persistSessionAsync()
            return
        }
        val items = activeSongs.map { it.toMediaItem() }
        controller.setMediaItems(items, activeIndex, 0L)
        controller.repeatMode = queueManager.repeatMode.toMedia3RepeatMode()
        controller.volume = 1.0f
        controller.prepare()
        controller.play()
        startProgressPolling()
        persistSessionAsync()
        updateActiveItemArtworkAsync(current)
    }

    fun togglePlayPause() {
        val controller = mediaController
        if (controller == null) {
            connectToService()
            return
        }
        if (controller.isPlaying) {
            controller.pause()
        } else {
            if (controller.mediaItemCount == 0 && queueManager.currentQueue.isNotEmpty()) {
                val mediaItems = queueManager.currentQueue.map { it.toMediaItem() }
                val restoredPos = _positionMs.value
                controller.setMediaItems(mediaItems, queueManager.currentIndex, restoredPos)
                controller.prepare()
            } else if (controller.playbackState == Player.STATE_IDLE) {
                controller.prepare()
            }
            controller.volume = 1.0f
            controller.play()
        }
    }

    fun pause() {
        mediaController?.let {
            it.pause()
            it.volume = 1.0f
        }
        _playbackState.update { it.copy(isPlaying = false, isCrossfading = false) }
    }

    fun seekTo(positionMs: Long) {
        val duration = _playbackState.value.durationMs.coerceAtLeast(1L)
        val target = positionMs.coerceIn(0L, duration)
        lastSeekAtMs = System.currentTimeMillis()
        mediaController?.let {
            it.seekTo(target)
            if (!_playbackState.value.sleepTimer.isActive) {
                it.volume = 1.0f
            }
        }
        _positionMs.value = target
        _playbackState.update { it.copy(positionMs = target, isCrossfading = false) }
        persistSessionAsync()
    }

    fun skipToNext() {
        val nextIndex = queueManager.resolveNextIndex(fromAutoCompletion = false)
        if (nextIndex < 0) return
        selectQueueItem(nextIndex)
    }

    fun skipToPrevious() {
        val pos = _positionMs.value
        if (pos > 3500L) {
            seekTo(0L)
            return
        }
        if (queueManager.currentIndex == 0 && queueManager.repeatMode != RepeatModeState.ALL) {
            seekTo(0L)
            return
        }
        val prevIndex = queueManager.resolvePreviousIndex(pos)
        if (prevIndex >= 0) {
            selectQueueItem(prevIndex)
        }
    }

    fun selectQueueItem(index: Int) {
        val prevSongId = _playbackState.value.currentSong?.id
        val song = queueManager.selectIndex(index) ?: return
        if (song.id != prevSongId) {
            flushActiveListeningDuration(forceWrite = true)
        }
        _positionMs.value = 0L
        _playbackState.update {
            it.copy(
                currentSong = song,
                currentQueueIndex = index,
                positionMs = 0L,
                durationMs = song.durationMs,
                isPlaying = mediaController != null,
                isCrossfading = false,
                abLoopStartMs = if (song.id != prevSongId) null else it.abLoopStartMs,
                abLoopEndMs = if (song.id != prevSongId) null else it.abLoopEndMs
            )
        }
        val controller = mediaController ?: run {
            connectToService()
            return
        }
        if (!_playbackState.value.sleepTimer.isActive) {
            controller.volume = 1.0f
        }
        if (index in 0 until controller.mediaItemCount) {
            controller.seekToDefaultPosition(index)
            controller.play()
        } else {
            controller.setMediaItems(queueManager.currentQueue.map { it.toMediaItem() }, index, 0L)
            controller.prepare()
            controller.play()
        }
        persistSessionAsync()
    }

    fun toggleShuffle() {
        val newShuffle = !queueManager.shuffleEnabled
        val newIndex = queueManager.setShuffle(newShuffle)
        val newQueue = queueManager.currentQueue
        val pos = mediaController?.currentPosition ?: _playbackState.value.positionMs

        _playbackState.update {
            it.copy(
                shuffleEnabled = newShuffle,
                queue = newQueue,
                currentQueueIndex = newIndex
            )
        }

        val controller = mediaController ?: return
        if (newQueue.isNotEmpty() && newIndex >= 0) {
            val wasPlaying = controller.isPlaying
            controller.setMediaItems(newQueue.map { it.toMediaItem() }, newIndex, pos)
            controller.prepare()
            if (wasPlaying) controller.play()
        }
        persistSessionAsync()
    }

    fun cycleRepeatMode() {
        val nextMode = queueManager.cycleRepeatMode()
        mediaController?.repeatMode = nextMode.toMedia3RepeatMode()
        _playbackState.update { it.copy(repeatMode = nextMode) }
        persistSessionAsync()
    }

    fun setPlaybackMode(shuffle: Boolean, repeatMode: RepeatModeState) {
        val oldShuffle = queueManager.shuffleEnabled
        val oldRepeat = queueManager.repeatMode

        if (oldShuffle != shuffle) {
            queueManager.setShuffle(shuffle)
            val newQueue = queueManager.currentQueue
            val newIndex = queueManager.currentIndex
            val pos = mediaController?.currentPosition ?: _playbackState.value.positionMs

            _playbackState.update {
                it.copy(
                    shuffleEnabled = shuffle,
                    queue = newQueue,
                    currentQueueIndex = newIndex
                )
            }

            val controller = mediaController
            if (controller != null && newQueue.isNotEmpty() && newIndex >= 0) {
                val wasPlaying = controller.isPlaying
                controller.setMediaItems(newQueue.map { it.toMediaItem() }, newIndex, pos)
                controller.prepare()
                if (wasPlaying) controller.play()
            }
        }

        if (oldRepeat != repeatMode) {
            queueManager.setRepeatMode(repeatMode)
            mediaController?.repeatMode = repeatMode.toMedia3RepeatMode()
            _playbackState.update { it.copy(repeatMode = repeatMode) }
        }

        persistSessionAsync()
    }

    fun playNext(song: Song) {
        val wasEmpty = queueManager.currentQueue.isEmpty()
        if (wasEmpty) {
            playSongs(listOf(song), 0, shuffle = queueManager.shuffleEnabled)
            return
        }
        val insertIdx = queueManager.playNext(song)
        _playbackState.update {
            it.copy(
                currentSong = queueManager.currentSong,
                queue = queueManager.currentQueue,
                currentQueueIndex = queueManager.currentIndex
            )
        }
        mediaController?.addMediaItem(insertIdx.coerceIn(0, mediaController?.mediaItemCount ?: 0), song.toMediaItem())
        persistSessionAsync()
    }

    fun addToQueue(song: Song) {
        val wasEmpty = queueManager.currentQueue.isEmpty()
        if (wasEmpty) {
            playSongs(listOf(song), 0, shuffle = queueManager.shuffleEnabled)
            return
        }
        queueManager.addToQueue(song)
        _playbackState.update {
            it.copy(
                currentSong = queueManager.currentSong,
                queue = queueManager.currentQueue,
                currentQueueIndex = queueManager.currentIndex
            )
        }
        mediaController?.addMediaItem(song.toMediaItem())
        persistSessionAsync()
    }

    fun playAllNext(songs: List<Song>) {
        if (songs.isEmpty()) return
        if (queueManager.currentQueue.isEmpty()) {
            playSongs(songs, 0, shuffle = queueManager.shuffleEnabled)
            return
        }
        val insertIdx = queueManager.playAllNext(songs)
        if (insertIdx < 0) return
        _playbackState.update {
            it.copy(
                currentSong = queueManager.currentSong,
                queue = queueManager.currentQueue,
                currentQueueIndex = queueManager.currentIndex
            )
        }
        val controller = mediaController
        if (controller != null) {
            controller.addMediaItems(
                insertIdx.coerceIn(0, controller.mediaItemCount),
                songs.map { it.toMediaItem() }
            )
        }
        persistSessionAsync()
    }

    fun addAllToQueue(songs: List<Song>) {
        if (songs.isEmpty()) return
        if (queueManager.currentQueue.isEmpty()) {
            playSongs(songs, 0, shuffle = queueManager.shuffleEnabled)
            return
        }
        queueManager.addAllToQueue(songs)
        _playbackState.update {
            it.copy(
                currentSong = queueManager.currentSong,
                queue = queueManager.currentQueue,
                currentQueueIndex = queueManager.currentIndex
            )
        }
        mediaController?.addMediaItems(songs.map { it.toMediaItem() })
        persistSessionAsync()
    }

    fun toggleAbLoopPoint(): String {
        val state = _playbackState.value
        if (state.currentSong == null) return "No track playing"
        val pos = _positionMs.value.coerceAtLeast(0L)
        val duration = state.durationMs.coerceAtLeast(1L)
        val a = state.abLoopStartMs
        val b = state.abLoopEndMs
        return when {
            a == null -> {
                _playbackState.update { it.copy(abLoopStartMs = pos, abLoopEndMs = null) }
                "Loop Point A set"
            }
            b == null -> {
                val (startMs, endMs) = when {
                    pos >= a + 500L -> a to pos
                    pos <= a - 500L -> pos to a
                    else -> a to (a + 1500L).coerceAtMost(duration)
                }
                if (endMs <= startMs) {
                    _playbackState.update { it.copy(abLoopStartMs = null, abLoopEndMs = null) }
                    "A–B loop cleared"
                } else {
                    _playbackState.update { it.copy(abLoopStartMs = startMs, abLoopEndMs = endMs) }
                    seekTo(startMs)
                    "A–B loop active"
                }
            }
            else -> {
                _playbackState.update { it.copy(abLoopStartMs = null, abLoopEndMs = null) }
                "A–B loop cleared"
            }
        }
    }

    fun clearAbLoop() {
        if (_playbackState.value.abLoopStartMs != null || _playbackState.value.abLoopEndMs != null) {
            _playbackState.update { it.copy(abLoopStartMs = null, abLoopEndMs = null) }
        }
    }

    fun moveQueueItem(fromIndex: Int, toIndex: Int) {
        if (!queueManager.moveQueueItem(fromIndex, toIndex)) return
        _playbackState.update {
            it.copy(
                queue = queueManager.currentQueue,
                currentQueueIndex = queueManager.currentIndex
            )
        }
        val controller = mediaController ?: return
        if (fromIndex in 0 until controller.mediaItemCount && toIndex in 0 until controller.mediaItemCount) {
            controller.moveMediaItem(fromIndex, toIndex)
        }
        persistSessionAsync()
    }

    fun removeQueueItem(index: Int) {
        val removingCurrent = index == queueManager.currentIndex
        if (!queueManager.removeQueueItem(index)) return
        val nextCurrent = queueManager.currentSong
        if (removingCurrent || nextCurrent == null) {
            _positionMs.value = 0L
        }
        _playbackState.update {
            it.copy(
                currentSong = nextCurrent,
                queue = queueManager.currentQueue,
                currentQueueIndex = queueManager.currentIndex,
                positionMs = if (removingCurrent || nextCurrent == null) 0L else it.positionMs,
                durationMs = if (nextCurrent == null) 0L else if (removingCurrent) nextCurrent.durationMs else it.durationMs,
                isPlaying = if (queueManager.currentQueue.isEmpty()) false else it.isPlaying,
                isCrossfading = if (removingCurrent) false else it.isCrossfading
            )
        }
        val controller = mediaController
        if (controller != null) {
            if (index in 0 until controller.mediaItemCount) {
                controller.removeMediaItem(index)
            }
            if (removingCurrent && queueManager.currentQueue.isEmpty()) {
                controller.stop()
                controller.volume = 1.0f
            }
        }
        persistSessionAsync()
    }

    fun setPlaybackSpeedAndPitch(speed: Float, pitch: Float = _playbackState.value.playbackPitch) {
        val safeSpeed = speed.coerceIn(0.5f, 2.0f)
        val safePitch = pitch.coerceIn(0.5f, 2.0f)
        mediaController?.playbackParameters = PlaybackParameters(safeSpeed, safePitch)
        _playbackState.update {
            it.copy(playbackSpeed = safeSpeed, playbackPitch = safePitch)
        }
        persistSessionAsync()
    }

    fun startSleepTimer(durationMinutes: Int, stopAtEndOfTrack: Boolean = false, fadeOut: Boolean = true) {
        sleepTimerJob?.cancel()
        if (stopAtEndOfTrack && durationMinutes <= 0) {
            _playbackState.update {
                it.copy(
                    sleepTimer = SleepTimerState(
                        isActive = true,
                        remainingMs = (_playbackState.value.durationMs - _positionMs.value).coerceAtLeast(0L),
                        totalDurationMinutes = 0,
                        stopAtEndOfTrack = true,
                        fadeOutEnabled = fadeOut
                    )
                )
            }
            sleepTimerJob = scope.launch {
                while (_playbackState.value.sleepTimer.isActive && _playbackState.value.sleepTimer.stopAtEndOfTrack) {
                    val remaining = (_playbackState.value.durationMs - _positionMs.value).coerceAtLeast(0L)
                    _playbackState.update { state ->
                        state.copy(sleepTimer = state.sleepTimer.copy(remainingMs = remaining))
                    }
                    delay(500L)
                }
            }
            return
        }

        val totalMs = durationMinutes.coerceAtLeast(1) * 60_000L
        _playbackState.update {
            it.copy(
                sleepTimer = SleepTimerState(
                    isActive = true,
                    remainingMs = totalMs,
                    totalDurationMinutes = durationMinutes,
                    stopAtEndOfTrack = stopAtEndOfTrack,
                    fadeOutEnabled = fadeOut
                )
            )
        }

        sleepTimerJob = scope.launch {
            var remaining = totalMs
            while (remaining > 0L) {
                delay(1000L)
                remaining = (remaining - 1000L).coerceAtLeast(0L)
                _playbackState.update { state ->
                    state.copy(sleepTimer = state.sleepTimer.copy(remainingMs = remaining))
                }
                if (fadeOut && !stopAtEndOfTrack && remaining in 1L..10_000L) {
                    val fadeVol = (remaining / 10_000f).coerceIn(0.05f, 1.0f)
                    mediaController?.volume = fadeVol
                }
            }
            if (stopAtEndOfTrack) {
                mediaController?.volume = 1.0f
                _playbackState.update { state ->
                    state.copy(sleepTimer = state.sleepTimer.copy(remainingMs = 0L))
                }
            } else {
                mediaController?.pause()
                mediaController?.volume = 1.0f
                cancelSleepTimer()
            }
        }
    }

    fun cancelSleepTimer() {
        sleepTimerJob?.cancel()
        sleepTimerJob = null
        mediaController?.volume = 1.0f
        _playbackState.update {
            it.copy(sleepTimer = SleepTimerState(isActive = false))
        }
    }

    fun refreshCurrentSongFavoriteState(songId: Long, isFavorite: Boolean) {
        _playbackState.update { state ->
            val updatedCurrent = if (state.currentSong?.id == songId) {
                state.currentSong.copy(isFavorite = isFavorite)
            } else state.currentSong
            val updatedQueue = state.queue.map { if (it.id == songId) it.copy(isFavorite = isFavorite) else it }
            state.copy(currentSong = updatedCurrent, queue = updatedQueue)
        }
    }

    private fun startProgressPolling() {
        progressPollingJob?.cancel()
        progressPollingJob = scope.launch {
            var lastPeriodicPersistMs = System.currentTimeMillis()
            while (true) {
                val controller = mediaController
                if (controller != null && controller.isPlaying) {
                    val pos = controller.currentPosition.coerceAtLeast(0L)
                    val dur = controller.duration.takeIf { it > 0 }
                        ?: _playbackState.value.currentSong?.durationMs
                        ?: 0L

                    val crossfadeSec = latestSettings.crossfadeDurationSec
                    val crossfadeMs = crossfadeSec * 1000L
                    val sleepTimerActive = _playbackState.value.sleepTimer.isActive
                    val recentlySeeked = (System.currentTimeMillis() - lastSeekAtMs) < 3500L
                    var crossfadingNow = false

                    if (crossfadeMs > 0L && dur > crossfadeMs * 2 && !sleepTimerActive) {
                        val remaining = (dur - pos).coerceAtLeast(0L)
                        when {
                            remaining in 1L..crossfadeMs -> {
                                crossfadingNow = true
                                controller.volume = (remaining.toFloat() / crossfadeMs.toFloat()).coerceIn(0.15f, 1.0f)
                            }
                            !recentlySeeked && pos in 0L..minOf(crossfadeMs, 3000L) -> {
                                crossfadingNow = true
                                controller.volume = (pos.toFloat() / minOf(crossfadeMs, 3000L).toFloat()).coerceIn(0.20f, 1.0f)
                            }
                        }
                    }

                    if (!crossfadingNow && !sleepTimerActive && controller.volume < 0.99f) {
                        controller.volume = 1.0f
                    }

                    _positionMs.value = pos
                    val snapshot = _playbackState.value
                    val loopStart = snapshot.abLoopStartMs
                    val loopEnd = snapshot.abLoopEndMs
                    if (loopStart != null && loopEnd != null && loopEnd > loopStart && pos >= loopEnd) {
                        seekTo(loopStart)
                    }
                    if (snapshot.durationMs != dur || snapshot.isCrossfading != crossfadingNow) {
                        _playbackState.update {
                            it.copy(
                                durationMs = dur,
                                isCrossfading = crossfadingNow
                            )
                        }
                    }

                    val now = System.currentTimeMillis()
                    if (lastListenTickWallMs > 0L) {
                        val delta = (now - lastListenTickWallMs).coerceIn(0L, 1000L)
                        activeAccumulatedListenMs += delta
                    }
                    lastListenTickWallMs = now

                    if (now - lastPeriodicPersistMs >= 5000L) {
                        lastPeriodicPersistMs = now
                        flushActiveListeningDuration(forceWrite = false)
                        persistSessionAsync()
                    }
                } else {
                    lastListenTickWallMs = 0L
                }
                delay(50L) // Smooth 20Hz position emission isolated to _positionMs
            }
        }
    }

    private fun flushActiveListeningDuration(forceWrite: Boolean) {
        val now = System.currentTimeMillis()
        if (lastListenTickWallMs > 0L && mediaController?.isPlaying == true) {
            val delta = (now - lastListenTickWallMs).coerceIn(0L, 1000L)
            activeAccumulatedListenMs += delta
            lastListenTickWallMs = now
        } else if (forceWrite) {
            lastListenTickWallMs = 0L
        }
        val historyId = activePlayHistoryId
        val duration = activeAccumulatedListenMs
        if (historyId > 0L && duration > 0L) {
            scope.launch {
                libraryRepository.updatePlayHistoryDuration(historyId, duration)
            }
        }
        if (forceWrite && mediaController?.isPlaying != true) {
            lastListenTickWallMs = 0L
        }
    }

    private fun stopProgressPolling() {
        progressPollingJob?.cancel()
        progressPollingJob = null
    }

    private fun persistSessionAsync() {
        saveSessionJob?.cancel()
        saveSessionJob = scope.launch(Dispatchers.IO) {
            delay(350L)
            val state = _playbackState.value
            preferencesRepository.savePlaybackSession(
                queueSongIds = state.queue.map { it.id },
                currentIndex = state.currentQueueIndex,
                positionMs = _positionMs.value,
                shuffleEnabled = state.shuffleEnabled,
                repeatMode = state.repeatMode,
                playbackSpeed = state.playbackSpeed,
                playbackPitch = state.playbackPitch
            )
        }
    }

    private fun updateActiveItemArtworkAsync(song: Song) {
        scope.launch(Dispatchers.IO) {
            val artUri = getOrCreateNotificationArtworkUri(song)
            withContext(Dispatchers.Main) {
                val controller = mediaController ?: return@withContext
                val currentIndex = controller.currentMediaItemIndex
                if (currentIndex in 0 until controller.mediaItemCount) {
                    val currentItem = controller.getMediaItemAt(currentIndex)
                    if (currentItem.mediaId == song.id.toString()) {
                        val currentMeta = currentItem.mediaMetadata
                        
                        // Break infinite onMediaItemTransition loop
                        if (currentMeta.artworkUri == artUri) return@withContext
                        
                        val newMeta = currentMeta.buildUpon()
                            .setArtworkUri(artUri)
                            .build()
                        val updatedItem = currentItem.buildUpon()
                            .setMediaMetadata(newMeta)
                            .build()
                        controller.replaceMediaItem(currentIndex, updatedItem)
                    }
                }
            }
        }
    }

    private fun getOrCreateNotificationArtworkUri(song: Song): Uri? {
        try {
            if (!song.albumArtUri.isNullOrBlank()) {
                if (song.albumArtUri.startsWith("file://") || song.albumArtUri.startsWith("/")) {
                    val file = File(song.albumArtUri.removePrefix("file://"))
                    if (file.exists()) return Uri.fromFile(file)
                }
            }

            val artCacheDir = File(context.cacheDir, "notif_artwork").apply { if (!exists()) mkdirs() }
            val artFile = File(artCacheDir, "art_${song.id}_${song.customArtworkUpdatedAtMs}.jpg")
            if (artFile.exists() && artFile.length() > 0) {
                return Uri.fromFile(artFile)
            }

            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(context, Uri.parse(song.contentUri))
                val picture = retriever.embeddedPicture
                if (picture != null && picture.isNotEmpty()) {
                    FileOutputStream(artFile).use { fos ->
                        fos.write(picture)
                    }
                    if (artFile.exists() && artFile.length() > 0) {
                        return Uri.fromFile(artFile)
                    }
                }
            } catch (_: Throwable) {
            } finally {
                runCatching { retriever.release() }
            }
        } catch (_: Throwable) {
        }
        return null
    }

    private fun Song.toMediaItem(): MediaItem {
        val metadataBuilder = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setGenre(genre)
            .setTrackNumber(trackNumber)
            .setDiscNumber(discNumber)
            .setReleaseYear(year.takeIf { it > 0 })

        return MediaItem.Builder()
            .setMediaId(id.toString())
            .setUri(Uri.parse(contentUri))
            .setMediaMetadata(metadataBuilder.build())
            .build()
    }

    private fun RepeatModeState.toMedia3RepeatMode(): Int = when (this) {
        RepeatModeState.OFF -> Player.REPEAT_MODE_OFF
        RepeatModeState.ALL -> Player.REPEAT_MODE_ALL
        RepeatModeState.ONE -> Player.REPEAT_MODE_ONE
    }
}
