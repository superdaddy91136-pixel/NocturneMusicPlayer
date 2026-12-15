package com.nocturne.music.playback

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.core.content.ContextCompat
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.ListenableFuture
import com.nocturne.music.MainActivity
import com.nocturne.music.R
import com.nocturne.music.datastore.UserPreferencesRepository
import com.nocturne.music.library.LibraryRepository
import com.nocturne.music.model.EqualizerState
import com.nocturne.music.model.RepeatModeState
import com.nocturne.music.model.Song
import com.nocturne.music.widget.NocturnePlaybackWidgetProvider
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.guava.future
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject

/**
 * Foreground Media3 playback service providing lock-screen controls,
 * system media notification, Bluetooth/headset button handling, audio focus,
 * hardware audio effects, and playback resumption.
 */
@AndroidEntryPoint
class PlaybackService : MediaSessionService() {

    @Inject lateinit var audioEffectsController: AudioEffectsController
    @Inject lateinit var preferencesRepository: UserPreferencesRepository
    @Inject lateinit var libraryRepository: LibraryRepository

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var mediaSession: MediaSession? = null
    private var exoPlayer: ExoPlayer? = null

    private var latestEqualizerState: EqualizerState = EqualizerState()
    private var resumeOnBluetoothConnect: Boolean = false
    private var pauseOnZeroVolume: Boolean = true

    private var audioManager: AudioManager? = null
    private var audioDeviceCallback: AudioDeviceCallback? = null
    private var volumeReceiver: BroadcastReceiver? = null
    private var isDeviceCallbackPrimed: Boolean = false
    private var widgetSyncJob: Job? = null

    override fun onCreate() {
        super.onCreate()

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val player = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_LOCAL)
            .build()
            .apply {
                pauseAtEndOfMediaItems = false
            }

        exoPlayer = player

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                if (audioSessionId > 0) {
                    audioEffectsController.bindToAudioSession(audioSessionId, latestEqualizerState)
                }
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                syncWidgetStateAsync(player)
            }

            override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
                syncWidgetStateAsync(player)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                syncWidgetStateAsync(player)
            }
        })

        serviceScope.launch {
            val initialEq = preferencesRepository.equalizerStateFlow.first()
            latestEqualizerState = initialEq
            if (player.audioSessionId > 0) {
                audioEffectsController.bindToAudioSession(player.audioSessionId, initialEq)
            }
            preferencesRepository.equalizerStateFlow.collectLatest { eqState ->
                latestEqualizerState = eqState
                if (player.audioSessionId > 0) {
                    audioEffectsController.bindToAudioSession(player.audioSessionId, eqState)
                } else {
                    audioEffectsController.applyEqualizerState(eqState)
                }
            }
        }

        serviceScope.launch {
            preferencesRepository.userSettingsFlow.collectLatest { settings ->
                player.pauseAtEndOfMediaItems = !settings.gaplessPlayback
                resumeOnBluetoothConnect = settings.resumeOnBluetoothConnect
                pauseOnZeroVolume = settings.pauseOnZeroVolume
            }
        }

        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val sessionActivityPendingIntent = PendingIntent.getActivity(
            this,
            0,
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val callback = object : MediaSession.Callback {
            override fun onPlaybackResumption(
                mediaSession: MediaSession,
                controller: MediaSession.ControllerInfo
            ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = serviceScope.future {
                buildSavedResumptionData(player)
            }
        }

        mediaSession = MediaSession.Builder(this, player)
            .setSessionActivity(sessionActivityPendingIntent)
            .setCallback(callback)
            .build()

        val notificationProvider = DefaultMediaNotificationProvider.Builder(this)
            .build()
            .apply {
                setSmallIcon(R.drawable.ic_music_note)
            }
        setMediaNotificationProvider(notificationProvider)

        registerAudioRoutingObservers(player)
    }

    private fun registerAudioRoutingObservers(player: ExoPlayer) {
        val am = getSystemService(AUDIO_SERVICE) as? AudioManager ?: return
        audioManager = am

        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                if (!isDeviceCallbackPrimed) {
                    isDeviceCallbackPrimed = true
                    return
                }
                if (!resumeOnBluetoothConnect || addedDevices.isNullOrEmpty()) return
                val hasPlaybackRoute = addedDevices.any { device ->
                    val isBleDevice = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                        device.type == AudioDeviceInfo.TYPE_BLE_HEADSET ||
                            device.type == AudioDeviceInfo.TYPE_BLE_SPEAKER
                    } else {
                        false
                    }
                    device.isSink && (
                        device.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP ||
                            device.type == AudioDeviceInfo.TYPE_WIRED_HEADSET ||
                            device.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES ||
                            device.type == AudioDeviceInfo.TYPE_USB_HEADSET ||
                            isBleDevice
                        )
                }
                if (hasPlaybackRoute && player.mediaItemCount > 0 && !player.isPlaying) {
                    if (player.playbackState == Player.STATE_IDLE) {
                        player.prepare()
                    }
                    player.play()
                }
            }
        }
        audioDeviceCallback = callback
        am.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))

        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (!pauseOnZeroVolume || intent?.action != "android.media.VOLUME_CHANGED_ACTION") return
                val streamType = intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_TYPE", -1)
                val newVolume = intent.getIntExtra("android.media.EXTRA_VOLUME_STREAM_VALUE", -1)
                val prevVolume = intent.getIntExtra("android.media.EXTRA_PREV_VOLUME_STREAM_VALUE", -1)
                if (streamType == AudioManager.STREAM_MUSIC && newVolume == 0 && prevVolume > 0 && player.isPlaying) {
                    player.pause()
                }
            }
        }
        volumeReceiver = receiver
        val filter = IntentFilter("android.media.VOLUME_CHANGED_ACTION")
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            ContextCompat.registerReceiver(this, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val result = super.onStartCommand(intent, flags, startId)
        val action = intent?.action
        if (action == NocturnePlaybackWidgetProvider.ACTION_WIDGET_PLAY_PAUSE ||
            action == NocturnePlaybackWidgetProvider.ACTION_WIDGET_NEXT ||
            action == NocturnePlaybackWidgetProvider.ACTION_WIDGET_PREV
        ) {
            handleWidgetAction(action)
        }
        return result
    }

    private fun handleWidgetAction(action: String) {
        val player = exoPlayer ?: return
        serviceScope.launch {
            if (player.mediaItemCount == 0) {
                val resumed = buildSavedResumptionData(player)
                if (resumed.mediaItems.isNotEmpty()) {
                    val startIdx = resumed.startIndex.coerceIn(0, resumed.mediaItems.lastIndex)
                    val startPos = resumed.startPositionMs.coerceAtLeast(0L)
                    player.setMediaItems(resumed.mediaItems, startIdx, startPos)
                    player.prepare()
                }
            }
            if (player.mediaItemCount == 0) {
                syncWidgetStateAsync(player)
                return@launch
            }
            when (action) {
                NocturnePlaybackWidgetProvider.ACTION_WIDGET_PLAY_PAUSE -> {
                    if (player.isPlaying) {
                        player.pause()
                    } else {
                        if (player.playbackState == Player.STATE_IDLE) {
                            player.prepare()
                        }
                        player.play()
                    }
                }
                NocturnePlaybackWidgetProvider.ACTION_WIDGET_NEXT -> {
                    if (player.hasNextMediaItem()) {
                        player.seekToNextMediaItem()
                    }
                    if (!player.isPlaying) {
                        if (player.playbackState == Player.STATE_IDLE) player.prepare()
                        player.play()
                    }
                }
                NocturnePlaybackWidgetProvider.ACTION_WIDGET_PREV -> {
                    if (player.currentPosition > 3500L) {
                        player.seekTo(0L)
                    } else if (player.hasPreviousMediaItem()) {
                        player.seekToPreviousMediaItem()
                    } else {
                        player.seekTo(0L)
                    }
                }
            }
            syncWidgetStateAsync(player)
        }
    }

    private suspend fun buildSavedResumptionData(
        player: ExoPlayer
    ): MediaSession.MediaItemsWithStartPosition {
        val saved = preferencesRepository.getPersistedPlaybackSession()
        val songs = libraryRepository.getSongsByIdsOrdered(saved.queueSongIds)
        if (songs.isEmpty()) {
            return MediaSession.MediaItemsWithStartPosition(emptyList(), C.INDEX_UNSET, C.TIME_UNSET)
        }
        val startIndex = saved.currentIndex.coerceIn(0, songs.lastIndex)
        val settings = preferencesRepository.userSettingsFlow.first()
        val posMs = if (settings.rememberPlaybackPosition) saved.positionMs else 0L
        player.repeatMode = when (saved.repeatMode) {
            RepeatModeState.OFF -> Player.REPEAT_MODE_OFF
            RepeatModeState.ALL -> Player.REPEAT_MODE_ALL
            RepeatModeState.ONE -> Player.REPEAT_MODE_ONE
        }
        return MediaSession.MediaItemsWithStartPosition(
            songs.map { it.toSessionMediaItem() },
            startIndex,
            posMs
        )
    }

    private fun syncWidgetStateAsync(player: ExoPlayer) {
        val mediaItem = player.currentMediaItem
        val meta = mediaItem?.mediaMetadata
        val title = meta?.title?.toString()
        val artist = meta?.artist?.toString()
        val artUri = meta?.artworkUri ?: mediaItem?.localConfiguration?.uri
        val isPlaying = player.isPlaying

        widgetSyncJob?.cancel()
        widgetSyncJob = serviceScope.launch {
            val bitmap = withContext(Dispatchers.IO) {
                decodeWidgetArtwork(artUri)
            }
            NocturnePlaybackWidgetProvider.updateAllWidgets(
                context = this@PlaybackService,
                title = title,
                artist = artist,
                isPlaying = isPlaying,
                artworkBitmap = bitmap
            )
        }
    }

    private fun decodeWidgetArtwork(uri: Uri?): Bitmap? {
        if (uri == null) return null
        return runCatching {
            val rawBitmap = if (uri.scheme == "file" || uri.scheme == null) {
                val path = uri.path ?: return@runCatching null
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(path, bounds)
                val maxDim = maxOf(bounds.outWidth, bounds.outHeight).coerceAtLeast(1)
                val sampleSize = (maxDim / 192).coerceAtLeast(1)
                BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sampleSize })
            } else {
                contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream)
                }
            }
            if (rawBitmap != null && (rawBitmap.width > 192 || rawBitmap.height > 192)) {
                val scale = 192f / maxOf(rawBitmap.width, rawBitmap.height)
                Bitmap.createScaledBitmap(
                    rawBitmap,
                    (rawBitmap.width * scale).toInt().coerceAtLeast(1),
                    (rawBitmap.height * scale).toInt().coerceAtLeast(1),
                    true
                )
            } else {
                rawBitmap
            }
        }.getOrNull()
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        val player = mediaSession?.player
        if (player == null || !player.playWhenReady || player.mediaItemCount == 0 || player.playbackState == Player.STATE_ENDED) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        audioDeviceCallback?.let { cb -> audioManager?.unregisterAudioDeviceCallback(cb) }
        volumeReceiver?.let { rec -> runCatching { unregisterReceiver(rec) } }
        audioDeviceCallback = null
        volumeReceiver = null
        serviceScope.cancel()
        audioEffectsController.releaseEffects()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        exoPlayer = null
        super.onDestroy()
    }

    private fun Song.toSessionMediaItem(): MediaItem {
        val metadata = MediaMetadata.Builder()
            .setTitle(title)
            .setArtist(artist)
            .setAlbumTitle(album)
            .setGenre(genre)
            .setTrackNumber(trackNumber)
            .setDiscNumber(discNumber)
            .setReleaseYear(year.takeIf { it > 0 })
            .build()
        return MediaItem.Builder()
            .setMediaId(id.toString())
            .setUri(Uri.parse(contentUri))
            .setMediaMetadata(metadata)
            .build()
    }
}
