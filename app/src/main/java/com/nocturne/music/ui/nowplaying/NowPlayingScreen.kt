package com.nocturne.music.ui.nowplaying

import android.view.WindowManager
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import androidx.compose.material.icons.rounded.BluetoothAudio
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.Speaker
import androidx.activity.ComponentActivity
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.basicMarquee
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Equalizer
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.RepeatOne
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.scale
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nocturne.music.designsystem.LocalArtworkAtmosphere
import com.nocturne.music.designsystem.NocturnePalette
import com.nocturne.music.model.LyricsDocument
import com.nocturne.music.model.PlaybackUiState
import com.nocturne.music.model.RepeatModeState
import com.nocturne.music.model.Song
import com.nocturne.music.model.TimeFormatUtils
import com.nocturne.music.model.UserSettings
import com.nocturne.music.ui.components.ArtworkImage
import com.nocturne.music.ui.components.FavoriteButton
import com.nocturne.music.ui.components.NowPlayingEqualizerBars
import com.nocturne.music.ui.lyrics.SynchronizedLyricsView
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.roundToLong

@Composable
private fun rememberActiveAudioDevice(): AudioDeviceInfo? {
    val context = LocalContext.current
    val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
    var activeDevice by remember { mutableStateOf<AudioDeviceInfo?>(null) }

    DisposableEffect(audioManager) {
        fun updateDevice() {
            val devices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS)
            val bluetooth = devices.find { it.type == AudioDeviceInfo.TYPE_BLUETOOTH_A2DP || it.type == AudioDeviceInfo.TYPE_BLE_HEADSET || it.type == AudioDeviceInfo.TYPE_BLUETOOTH_SCO }
            if (bluetooth != null) {
                activeDevice = bluetooth
                return
            }
            val wired = devices.find { it.type == AudioDeviceInfo.TYPE_WIRED_HEADSET || it.type == AudioDeviceInfo.TYPE_WIRED_HEADPHONES || it.type == AudioDeviceInfo.TYPE_USB_HEADSET || it.type == AudioDeviceInfo.TYPE_USB_DEVICE }
            if (wired != null) {
                activeDevice = wired
                return
            }
            activeDevice = devices.find { it.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER } ?: devices.firstOrNull()
        }

        updateDevice()

        val callback = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = updateDevice()
            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = updateDevice()
        }
        audioManager.registerAudioDeviceCallback(callback, null)
        onDispose { audioManager.unregisterAudioDeviceCallback(callback) }
    }
    return activeDevice
}


@Composable
fun NowPlayingScreen(
    songColor: Color,
    playbackState: PlaybackUiState,
    lyricsDocument: LyricsDocument,
    isLoadingLyrics: Boolean,
    userSettings: UserSettings,
    onCollapse: () -> Unit,
    onTogglePlayPause: () -> Unit,
    onSeekTo: (Long) -> Unit,
    onSkipNext: () -> Unit,
    onSkipPrevious: () -> Unit,
    onSetPlaybackMode: (Boolean, RepeatModeState) -> Unit,
    onPostStatusMessage: (String) -> Unit,
    onToggleFavorite: (Song) -> Unit,
    onSelectQueueIndex: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onRemoveQueueItem: (Int) -> Unit,
    onOpenTrackContext: (Song) -> Unit,
    onOpenSleepTimer: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onOpenPlaybackSpeed: () -> Unit,
    onEditArtworkClick: () -> Unit,
    onImportLrcClick: () -> Unit,
    onEditLyricsClick: () -> Unit,
    onFetchOnlineLyricsClick: () -> Unit,
    onAdjustLyricsOffsetMs: (Long) -> Unit,
    onNavigateToAlbum: (Long) -> Unit,
    onNavigateToArtist: (Long) -> Unit,
    onToggleLyricsMode: () -> Unit,
    modifier: Modifier = Modifier,
    positionMsFlow: StateFlow<Long>? = null,
    onToggleAbLoop: () -> Unit = {},
    onClearAbLoop: () -> Unit = {},
    onExportLrcClick: (() -> Unit)? = null,
    onSaveQueueAsPlaylist: () -> Unit = {}
) {
    val song = playbackState.currentSong ?: return
    val atmosphere = LocalArtworkAtmosphere.current
    val listState = rememberLazyListState()
    val coroutineScope = androidx.compose.runtime.rememberCoroutineScope()
    var showQueueSheet by remember { mutableStateOf(false) }
    var showLyricsInArtworkSpot by rememberSaveable { mutableStateOf(false) }

    // Return page scroll to top when switching songs
    LaunchedEffect(song.id) {
        listState.scrollToItem(0)
    }

    val context = LocalContext.current
    DisposableEffect(userSettings.keepScreenOnDuringLyrics) {
        val window = (context as? ComponentActivity)?.window
        if (userSettings.keepScreenOnDuringLyrics) {
            window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
        onDispose {
            window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    val animatedColor by animateColorAsState(
        targetValue = songColor,
        animationSpec = tween(500),
        label = "npBgColor"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(NocturnePalette.AmoledBlack)
            .pointerInput(Unit) { detectTapGestures { } }
    ) {
        // Dynamic background respecting DynamicBackgroundStyle
        when (userSettings.dynamicBackgroundStyle) {
            com.nocturne.music.model.DynamicBackgroundStyle.PURE_AMOLED -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(NocturnePalette.AmoledBlack)
                )
            }
            com.nocturne.music.model.DynamicBackgroundStyle.DEEP_MATTE -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    animatedColor.copy(alpha = 0.55f),
                                    NocturnePalette.AmoledBlack
                                )
                            )
                        )
                )
            }
            com.nocturne.music.model.DynamicBackgroundStyle.LIQUID_AMBIENT -> {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(
                            brush = Brush.verticalGradient(
                                colors = listOf(
                                    animatedColor,
                                    NocturnePalette.AmoledBlack
                                )
                            )
                        )
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            // Pinned top bar (does not scroll)
            NowPlayingTopBar(
                playbackSpeed = playbackState.playbackSpeed,
                hasLyricsToExport = lyricsDocument.lines.isNotEmpty() || lyricsDocument.rawText.isNotBlank(),
                onCollapse = onCollapse,
                onOpenPlaybackSpeed = onOpenPlaybackSpeed,
                onOpenEqualizer = onOpenEqualizer,
                onEditArtworkClick = onEditArtworkClick,
                onExportLrcClick = onExportLrcClick,
                onOpenQueue = { showQueueSheet = true },
                onMoreClick = { onOpenTrackContext(song) },
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)
            )

            // Scrollable content area below top bar
            LazyColumn(
                state = listState,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f)
                    .navigationBarsPadding(),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 4.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                // 1. First screenful: Player block
                item(key = "player_block") {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Spacer(modifier = Modifier.height(16.dp))

                        // Artwork stage or Interactive Lyrics stage in the artwork spot
                        Crossfade(
                            targetState = showLyricsInArtworkSpot,
                            animationSpec = tween(250),
                            label = "artworkLyricsToggle"
                        ) { showLyrics ->
                            if (showLyrics) {
                                SynchronizedLyricsView(
                                    lyricsDocument = lyricsDocument,
                                    isLoading = isLoadingLyrics,
                                    currentPositionMs = playbackState.positionMs,
                                    positionMsFlow = positionMsFlow,
                                    fontSizePreference = userSettings.lyricsFontSize,
                                    wordLevelKaraokeEnabled = userSettings.wordLevelKaraokeHighlight,
                                    onSeekToLine = onSeekTo,
                                    onImportLrcClick = onImportLrcClick,
                                    onEditLyricsClick = onEditLyricsClick,
                                    onFetchOnlineClick = onFetchOnlineLyricsClick,
                                    onExportLrcClick = if (lyricsDocument.lines.isNotEmpty() || lyricsDocument.rawText.isNotBlank()) onExportLrcClick else null,
                                    onAdjustOffsetMs = onAdjustLyricsOffsetMs,
                                    compactMode = true,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .aspectRatio(1f)
                                )
                            } else {
                                ArtworkShowcaseStage(
                                    song = song,
                                    smoothTransitions = userSettings.smoothArtworkTransitions,
                                    onSwipeNext = onSkipNext,
                                    onSwipePrevious = onSkipPrevious,
                                    onSwipeDownCollapse = onCollapse
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(20.dp))

                        // Track Metadata & Favorite Row
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxHeight(),
                                verticalArrangement = Arrangement.Center
                            ) {
                                key(song.id) {
                                    Text(
                                        text = song.title,
                                        style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                                        color = NocturnePalette.TextPrimary,
                                        maxLines = 1,
                                        softWrap = false,
                                        overflow = TextOverflow.Clip,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .basicMarquee(
                                                iterations = Int.MAX_VALUE,
                                                initialDelayMillis = 1500,
                                                velocity = 40.dp
                                            )
                                    )
                                }
                                Spacer(modifier = Modifier.height(2.dp))
                                key(song.id) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .basicMarquee(
                                                iterations = Int.MAX_VALUE,
                                                initialDelayMillis = 1500,
                                                velocity = 40.dp
                                            )
                                    ) {
                                        Text(
                                            text = song.artist,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = NocturnePalette.TextSecondary,
                                            maxLines = 1,
                                            softWrap = false,
                                            overflow = TextOverflow.Clip,
                                            modifier = Modifier.clickable {
                                                onCollapse()
                                                onNavigateToArtist(song.artistId)
                                            }
                                        )
                                        if (song.album.isNotBlank()) {
                                            Text(
                                                text = "  •  ",
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = NocturnePalette.TextMuted,
                                                maxLines = 1,
                                                softWrap = false
                                            )
                                            Text(
                                                text = song.album,
                                                style = MaterialTheme.typography.bodyMedium,
                                                color = NocturnePalette.TextSecondary,
                                                maxLines = 1,
                                                softWrap = false,
                                                overflow = TextOverflow.Clip,
                                                modifier = Modifier.clickable {
                                                    onCollapse()
                                                    onNavigateToAlbum(song.albumId)
                                                }
                                            )
                                        }
                                    }
                                }
                            }

                            Spacer(modifier = Modifier.width(12.dp))

                            FavoriteButton(
                                isFavorite = song.isFavorite,
                                onClick = { onToggleFavorite(song) },
                                iconSize = 26.dp,
                                buttonSize = 46.dp,
                                unfavoriteColor = NocturnePalette.TextSecondary
                            )
                        }

                        Spacer(modifier = Modifier.height(4.dp))

                        // Technical Audio Spec & Active Status Badges
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(NocturnePalette.GlassSurfaceMedium)
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = song.audioQualityBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NocturnePalette.TextSecondary
                                )
                            }

                            if (userSettings.crossfadeDurationSec > 0) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.White.copy(alpha = 0.16f))
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = "Crossfade ${userSettings.crossfadeDurationSec}s",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.White
                                    )
                                }
                            }

                            if (playbackState.sleepTimer.isActive) {
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(NocturnePalette.WarmAmber.copy(alpha = 0.18f))
                                        .clickable(onClick = onOpenSleepTimer)
                                        .padding(horizontal = 8.dp, vertical = 3.dp)
                                ) {
                                    Text(
                                        text = "Sleep ${TimeFormatUtils.formatDurationMillis(playbackState.sleepTimer.remainingMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NocturnePalette.WarmAmber
                                    )
                                }
                            }

                            val abLabel = when {
                                playbackState.abLoopStartMs != null && playbackState.abLoopEndMs != null ->
                                    "A ${TimeFormatUtils.formatDurationMillis(playbackState.abLoopStartMs)} • B ${TimeFormatUtils.formatDurationMillis(playbackState.abLoopEndMs)}"
                                playbackState.abLoopStartMs != null ->
                                    "A ${TimeFormatUtils.formatDurationMillis(playbackState.abLoopStartMs)} → B?"
                                else -> "A–B"
                            }
                            val abHighlighted = playbackState.abLoopStartMs != null
                            Box(
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(
                                        if (playbackState.isAbLoopActive) NocturnePalette.EmeraldGlow.copy(alpha = 0.22f)
                                        else if (abHighlighted) NocturnePalette.WarmAmber.copy(alpha = 0.18f)
                                        else NocturnePalette.GlassSurfaceMedium
                                    )
                                    .combinedClickable(
                                        onClick = onToggleAbLoop,
                                        onLongClick = onClearAbLoop
                                    )
                                    .padding(horizontal = 8.dp, vertical = 3.dp)
                            ) {
                                Text(
                                    text = abLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when {
                                        playbackState.isAbLoopActive -> NocturnePalette.EmeraldGlow
                                        abHighlighted -> NocturnePalette.WarmAmber
                                        else -> NocturnePalette.TextSecondary
                                    }
                                )
                            }
                        }

                        Spacer(modifier = Modifier.height(6.dp))

                        // Progress Scrub Bar & Timestamps (isolated position collector)
                        NowPlayingScrubBar(
                            durationMs = playbackState.durationMs,
                            fallbackPositionMs = playbackState.positionMs,
                            positionMsFlow = positionMsFlow,
                            onSeekTo = onSeekTo,
                            abLoopStartMs = playbackState.abLoopStartMs,
                            abLoopEndMs = playbackState.abLoopEndMs
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        // Primary Transport Controls
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            IconButton(
                                onClick = {
                                    when {
                                        !playbackState.shuffleEnabled && playbackState.repeatMode == RepeatModeState.OFF -> {
                                            onSetPlaybackMode(false, RepeatModeState.ALL)
                                            onPostStatusMessage("Repeat all")
                                        }
                                        !playbackState.shuffleEnabled && playbackState.repeatMode == RepeatModeState.ALL -> {
                                            onSetPlaybackMode(false, RepeatModeState.ONE)
                                            onPostStatusMessage("Repeat one")
                                        }
                                        !playbackState.shuffleEnabled && playbackState.repeatMode == RepeatModeState.ONE -> {
                                            onSetPlaybackMode(true, RepeatModeState.OFF)
                                            onPostStatusMessage("Shuffle on")
                                        }
                                        else -> {
                                            onSetPlaybackMode(false, RepeatModeState.OFF)
                                            onPostStatusMessage("Sequential")
                                        }
                                    }
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                val modeState = when {
                                    playbackState.shuffleEnabled -> 3
                                    playbackState.repeatMode == RepeatModeState.ALL -> 1
                                    playbackState.repeatMode == RepeatModeState.ONE -> 2
                                    else -> 0
                                }
                                if (modeState == 3 || modeState == 0) {
                                    val isShuffle = modeState == 3
                                    Icon(
                                        painter = androidx.compose.ui.res.painterResource(id = com.nocturne.music.R.drawable.ic_shuffle_new_custom),
                                        contentDescription = "Shuffle",
                                        tint = Color.Unspecified,
                                        modifier = Modifier
                                            .size(24.dp)
                                            .graphicsLayer(alpha = 0.99f)
                                            .drawWithCache {
                                                val brush = if (isShuffle) Brush.linearGradient(
                                                    colors = listOf(NocturnePalette.EmeraldGlow, Color(0xFF00E5FF))
                                                ) else Brush.linearGradient(
                                                    colors = listOf(Color.White, Color.White)
                                                )
                                                onDrawWithContent {
                                                    drawContent()
                                                    drawRect(brush, blendMode = androidx.compose.ui.graphics.BlendMode.SrcIn)
                                                }
                                            }
                                    )
                                } else {
                                    Icon(
                                        imageVector = when (modeState) {
                                            1 -> Icons.Rounded.Repeat
                                            2 -> Icons.Rounded.RepeatOne
                                            else -> Icons.Rounded.Repeat
                                        },
                                        contentDescription = "Playback Mode",
                                        tint = Color.White,
                                        modifier = Modifier.size(24.dp)
                                    )
                                }
                            }

                            IconButton(
                                onClick = onSkipPrevious,
                                modifier = Modifier.size(56.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipPrevious,
                                    contentDescription = "Previous",
                                    tint = NocturnePalette.TextPrimary,
                                    modifier = Modifier.size(38.dp)
                                )
                            }

                            Box(
                                modifier = Modifier
                                    .size(68.dp)
                                    .shadow(
                                        elevation = 10.dp,
                                        shape = CircleShape,
                                        spotColor = Color.White.copy(alpha = 0.2f)
                                    )
                                    .clip(CircleShape)
                                    .background(Color.White)
                                    .clickable(onClick = onTogglePlayPause),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    imageVector = if (playbackState.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = "Play or Pause",
                                    tint = NocturnePalette.AmoledBlack,
                                    modifier = Modifier.size(34.dp)
                                )
                            }

                            IconButton(
                                onClick = onSkipNext,
                                modifier = Modifier.size(56.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.SkipNext,
                                    contentDescription = "Next",
                                    tint = NocturnePalette.TextPrimary,
                                    modifier = Modifier.size(38.dp)
                                )
                            }

                            IconButton(
                                onClick = onOpenSleepTimer,
                                modifier = Modifier.size(48.dp)
                            ) {
                                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                    val isSleepActive = playbackState.sleepTimer.isActive
                                    Icon(
                                        painter = androidx.compose.ui.res.painterResource(id = com.nocturne.music.R.drawable.ic_timer_custom),
                                        contentDescription = "Sleep Timer",
                                        tint = Color.Unspecified,
                                        modifier = Modifier
                                            .size(24.2.dp)
                                            .graphicsLayer(alpha = 0.99f)
                                            .drawWithCache {
                                                val brush = if (isSleepActive) Brush.linearGradient(
                                                    colors = listOf(NocturnePalette.EmeraldGlow, Color(0xFF00E5FF))
                                                ) else Brush.linearGradient(
                                                    colors = listOf(Color.White, Color.White)
                                                )
                                                onDrawWithContent {
                                                    drawContent()
                                                    drawRect(brush, blendMode = androidx.compose.ui.graphics.BlendMode.SrcIn)
                                                }
                                            }
                                    )
                                    if (isSleepActive) {
                                        Spacer(modifier = Modifier.height(1.dp))
                                        Text(
                                            text = TimeFormatUtils.formatDurationMillis(playbackState.sleepTimer.remainingMs),
                                            style = MaterialTheme.typography.labelSmall.copy(fontSize = 8.sp),
                                            color = Color.White,
                                            maxLines = 1
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // 2. Extra actions row (Audio Output & Queue) between controls and lyrics
                item(key = "extra_actions_row") {
                    Spacer(modifier = Modifier.height(16.dp))

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        // Audio Output Button (Left)
                        val activeDevice = rememberActiveAudioDevice()
                        val context = LocalContext.current
                        val outputIcon = when (activeDevice?.type) {
                            AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                            AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                            AudioDeviceInfo.TYPE_BLE_HEADSET -> Icons.Rounded.BluetoothAudio
                            AudioDeviceInfo.TYPE_WIRED_HEADSET,
                            AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                            AudioDeviceInfo.TYPE_USB_HEADSET,
                            AudioDeviceInfo.TYPE_USB_DEVICE -> Icons.Rounded.Headphones
                            else -> Icons.Rounded.Speaker
                        }
                        
                        var showDeviceMenu by remember { mutableStateOf(false) }
                        val audioManager = remember { context.getSystemService(Context.AUDIO_SERVICE) as AudioManager }
                        val allDevices = remember(showDeviceMenu) {
                            if (showDeviceMenu) {
                                val rawDevices = audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).filter {
                                    it.isSink && it.type != AudioDeviceInfo.TYPE_TELEPHONY
                                }
                                val out = mutableListOf<AudioDeviceInfo>()
                                var hasInternal = false
                                for (d in rawDevices) {
                                    val isInternal = d.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER ||
                                                     d.type == AudioDeviceInfo.TYPE_BUILTIN_EARPIECE ||
                                                     d.type == AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE
                                    if (isInternal) {
                                        if (!hasInternal) {
                                            out.add(d)
                                            hasInternal = true
                                        }
                                    } else {
                                        out.add(d)
                                    }
                                }
                                out.distinctBy {
                                    val name = it.productName.toString().takeIf { it.isNotBlank() } ?: "Unknown"
                                    "${name}_${it.type}"
                                }
                            } else emptyList()
                        }
                        
                        val permissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
                            androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
                        ) { granted ->
                            if (granted) {
                                showDeviceMenu = true
                            } else {
                                onPostStatusMessage("Bluetooth permission is needed to list Bluetooth audio devices")
                            }
                        }

                        Box {
                            IconButton(
                                onClick = {
                                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
                                        androidx.core.content.ContextCompat.checkSelfPermission(context, android.Manifest.permission.BLUETOOTH_CONNECT) != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                                        permissionLauncher.launch(android.Manifest.permission.BLUETOOTH_CONNECT)
                                    } else {
                                        showDeviceMenu = true
                                    }
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = outputIcon,
                                    contentDescription = "Audio Output",
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                            
                            DropdownMenu(
                                expanded = showDeviceMenu,
                                onDismissRequest = { showDeviceMenu = false },
                                modifier = Modifier
                                    .background(NocturnePalette.ObsidianSurface, RoundedCornerShape(16.dp))
                                    .padding(8.dp)
                            ) {
                                Text(
                                    text = "Audio Output",
                                    style = MaterialTheme.typography.titleMedium,
                                    color = NocturnePalette.TextSecondary,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                                )
                                Spacer(modifier = Modifier.height(4.dp))
                                allDevices.forEach { device ->
                                    val isCurrent = device.id == activeDevice?.id
                                    val deviceIcon = when (device.type) {
                                        AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
                                        AudioDeviceInfo.TYPE_BLUETOOTH_SCO,
                                        AudioDeviceInfo.TYPE_BLE_HEADSET -> Icons.Rounded.BluetoothAudio
                                        AudioDeviceInfo.TYPE_WIRED_HEADSET,
                                        AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
                                        AudioDeviceInfo.TYPE_USB_HEADSET,
                                        AudioDeviceInfo.TYPE_USB_DEVICE -> Icons.Rounded.Headphones
                                        else -> Icons.Rounded.Speaker
                                    }
                                    
                                    val deviceName = try {
                                        device.productName.toString().takeIf { it.isNotBlank() } ?: when (device.type) {
                                            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER,
                                            AudioDeviceInfo.TYPE_BUILTIN_EARPIECE,
                                            AudioDeviceInfo.TYPE_BUILTIN_SPEAKER_SAFE -> "Phone Speaker"
                                            AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET -> "Wired Headphones"
                                            else -> "Bluetooth Device"
                                        }
                                    } catch (e: SecurityException) {
                                        "Bluetooth Device"
                                    }
                                    
                                    DropdownMenuItem(
                                        text = { 
                                            Text(
                                                text = deviceName,
                                                color = if (isCurrent) NocturnePalette.EmeraldGlow else Color.White,
                                                style = MaterialTheme.typography.bodyLarge,
                                                fontWeight = if (isCurrent) androidx.compose.ui.text.font.FontWeight.Bold else androidx.compose.ui.text.font.FontWeight.Normal
                                            )
                                        },
                                        leadingIcon = {
                                            Icon(
                                                imageVector = deviceIcon,
                                                contentDescription = null,
                                                tint = if (isCurrent) NocturnePalette.EmeraldGlow else NocturnePalette.TextSecondary,
                                                modifier = Modifier.size(24.dp)
                                            )
                                        },
                                        trailingIcon = if (isCurrent) {
                                            {
                                                Icon(
                                                    Icons.Rounded.CheckCircle,
                                                    contentDescription = "Selected",
                                                    tint = NocturnePalette.EmeraldGlow,
                                                    modifier = Modifier.size(20.dp)
                                                )
                                            }
                                        } else null,
                                        onClick = {
                                            showDeviceMenu = false
                                            val openedPanel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                                                runCatching {
                                                    val intent = Intent("com.android.settings.panel.action.MEDIA_OUTPUT").apply {
                                                        putExtra("com.android.settings.panel.extra.PACKAGE_NAME", context.packageName)
                                                        flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                                    }
                                                    context.startActivity(intent)
                                                    true
                                                }.getOrDefault(false)
                                            } else false
                                            if (!openedPanel) {
                                                runCatching {
                                                    context.startActivity(
                                                        Intent(Settings.ACTION_BLUETOOTH_SETTINGS).apply {
                                                            flags = Intent.FLAG_ACTIVITY_NEW_TASK
                                                        }
                                                    )
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        // Share & Queue Group (Right)
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Share Button
                            IconButton(
                                onClick = {
                                    val textToShare = buildString {
                                        append("Listening to ${song.title}")
                                        append(" by ${song.artist}")
                                        if (song.album.isNotBlank() && song.album != "Unknown Album" && song.album != "Music") {
                                            append(" from the album ${song.album}")
                                        }
                                    }
                                    val sendIntent = Intent().apply {
                                        action = Intent.ACTION_SEND
                                        putExtra(Intent.EXTRA_TEXT, textToShare)
                                        song.albumArtUri?.let { uriStr ->
                                            try {
                                                val uri = android.net.Uri.parse(uriStr)
                                                putExtra(Intent.EXTRA_STREAM, uri)
                                                type = "image/*"
                                                flags = Intent.FLAG_GRANT_READ_URI_PERMISSION
                                            } catch (_: Exception) {
                                                type = "text/plain"
                                            }
                                        } ?: run {
                                            type = "text/plain"
                                        }
                                    }
                                    val shareIntent = Intent.createChooser(sendIntent, "Share Track")
                                    context.startActivity(shareIntent)
                                },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    painter = androidx.compose.ui.res.painterResource(id = com.nocturne.music.R.drawable.ic_share_custom),
                                    contentDescription = "Share",
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }

                            // Queue Button (Right)
                            IconButton(
                                onClick = { showQueueSheet = true },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    painter = androidx.compose.ui.res.painterResource(id = com.nocturne.music.R.drawable.ic_queue_custom),
                                    contentDescription = "Queue",
                                    tint = Color.White,
                                    modifier = Modifier.size(24.dp)
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(24.dp))
                }

                // 3. Lyrics Card Preview (~260dp height, peeking in at bottom)
                item(key = "lyrics_card_preview") {
                    LyricsCardPreview(
                        lyricsDocument = lyricsDocument,
                        isLoading = isLoadingLyrics,
                        currentPositionMs = playbackState.positionMs,
                        positionMsFlow = positionMsFlow,
                        showLyricsInArtworkSpot = showLyricsInArtworkSpot,
                        onToggleLyricsMode = {
                            if (showLyricsInArtworkSpot) {
                                showLyricsInArtworkSpot = false
                            } else {
                                coroutineScope.launch { listState.scrollToItem(0) }
                                onToggleLyricsMode()
                            }
                        },
                        onSeekToLine = onSeekTo,
                        onImportLrcClick = onImportLrcClick,
                        onFetchOnlineClick = onFetchOnlineLyricsClick
                    )
                }

                // 4. Bottom padding so last content scrolls clear of system navigation area
                item(key = "bottom_padding") {
                    Spacer(modifier = Modifier.height(140.dp))
                }
            }
        }

        // Queue Bottom Sheet
        if (showQueueSheet) {
            val queueSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
            ModalBottomSheet(
                onDismissRequest = { showQueueSheet = false },
                sheetState = queueSheetState,
                containerColor = NocturnePalette.ObsidianSurface,
                contentColor = NocturnePalette.TextPrimary
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(520.dp)
                        .padding(horizontal = 16.dp, vertical = 8.dp)
                ) {
                    NowPlayingQueueStage(
                        queue = playbackState.queue,
                        currentIndex = playbackState.currentQueueIndex,
                        isPlaying = playbackState.isPlaying,
                        onSelectQueueIndex = {
                            onSelectQueueIndex(it)
                            showQueueSheet = false
                        },
                        onMoveQueueItem = onMoveQueueItem,
                        onRemoveQueueItem = onRemoveQueueItem,
                        onSaveQueueAsPlaylist = onSaveQueueAsPlaylist
                    )
                }
            }
        }
    }
}

@Composable
private fun NowPlayingTopBar(
    playbackSpeed: Float,
    hasLyricsToExport: Boolean,
    onCollapse: () -> Unit,
    onOpenPlaybackSpeed: () -> Unit,
    onOpenEqualizer: () -> Unit,
    onEditArtworkClick: () -> Unit,
    onExportLrcClick: (() -> Unit)?,
    onOpenQueue: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    var menuExpanded by remember { mutableStateOf(false) }

    Row(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onCollapse) {
            Icon(
                imageVector = Icons.Rounded.KeyboardArrowDown,
                contentDescription = "Minimize Player",
                tint = NocturnePalette.TextPrimary,
                modifier = Modifier.size(30.dp)
            )
        }

        // Three-dot menu button (top right)
        Box {
            IconButton(onClick = { menuExpanded = true }) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Options Menu",
                    tint = NocturnePalette.TextPrimary
                )
            }
            DropdownMenu(
                expanded = menuExpanded,
                onDismissRequest = { menuExpanded = false },
                containerColor = NocturnePalette.CharcoalElevated,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(0.8.dp, NocturnePalette.GlassBorderSpecular)
            ) {
                DropdownMenuItem(
                    text = {
                        Text(
                            "Queue",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = NocturnePalette.TextPrimary
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.QueueMusic,
                            contentDescription = null,
                            tint = NocturnePalette.EmeraldGlow,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onOpenQueue()
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            String.format("Playback speed (%.1fx)", playbackSpeed),
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = NocturnePalette.TextPrimary
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Speed,
                            contentDescription = null,
                            tint = NocturnePalette.EmeraldGlow,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onOpenPlaybackSpeed()
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            "DSP / EQ",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = NocturnePalette.TextPrimary
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Equalizer,
                            contentDescription = null,
                            tint = NocturnePalette.EmeraldGlow,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onOpenEqualizer()
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text(
                            "Edit artwork",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = NocturnePalette.TextPrimary
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            tint = NocturnePalette.EmeraldGlow,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onEditArtworkClick()
                    }
                )
                if (hasLyricsToExport && onExportLrcClick != null) {
                    DropdownMenuItem(
                        text = {
                            Text(
                                "Export .LRC lyrics",
                                style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                                color = NocturnePalette.TextPrimary
                            )
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Rounded.Download,
                                contentDescription = null,
                                tint = NocturnePalette.EmeraldGlow,
                                modifier = Modifier.size(20.dp)
                            )
                        },
                        onClick = {
                            menuExpanded = false
                            onExportLrcClick()
                        }
                    )
                }
                DropdownMenuItem(
                    text = {
                        Text(
                            "Song details",
                            style = MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Medium),
                            color = NocturnePalette.TextPrimary
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Info,
                            contentDescription = null,
                            tint = NocturnePalette.EmeraldGlow,
                            modifier = Modifier.size(20.dp)
                        )
                    },
                    onClick = {
                        menuExpanded = false
                        onMoreClick()
                    }
                )
            }
        }
    }
}

@Composable
private fun LyricsCardPreview(
    lyricsDocument: LyricsDocument,
    isLoading: Boolean,
    currentPositionMs: Long,
    showLyricsInArtworkSpot: Boolean,
    onToggleLyricsMode: () -> Unit,
    onSeekToLine: (Long) -> Unit,
    onImportLrcClick: () -> Unit,
    onFetchOnlineClick: () -> Unit,
    modifier: Modifier = Modifier,
    positionMsFlow: StateFlow<Long>? = null
) {
    val positionState = if (positionMsFlow != null) {
        positionMsFlow.collectAsStateWithLifecycle()
    } else {
        rememberUpdatedState(currentPositionMs)
    }
    val activeLineIndex by remember(lyricsDocument) {
        derivedStateOf {
            lyricsDocument.findActiveLineIndex(positionState.value + 200L).coerceAtLeast(0)
        }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(260.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(Color.White.copy(alpha = 0.10f))
            .padding(20.dp)
    ) {
        Column(
            modifier = Modifier.fillMaxSize()
        ) {
            Text(
                text = "Lyrics",
                style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
                color = NocturnePalette.TextPrimary
            )
            Spacer(modifier = Modifier.height(10.dp))

            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) {
                when {
                    isLoading -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                    lyricsDocument.isSynced && lyricsDocument.lines.isNotEmpty() -> {
                        Column(
                            modifier = Modifier.fillMaxWidth(),
                            verticalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            val visibleLines = lyricsDocument.lines.drop(activeLineIndex).take(4)
                            visibleLines.forEachIndexed { idx, line ->
                                val isCurrent = idx == 0
                                val textColor by animateColorAsState(
                                    targetValue = if (isCurrent) Color.White else Color.White.copy(alpha = 0.55f),
                                    animationSpec = tween(250),
                                    label = "previewTextColor"
                                )
                                val scale by animateFloatAsState(
                                    targetValue = if (isCurrent) 1.04f else 1.0f,
                                    animationSpec = tween(250),
                                    label = "previewTextScale"
                                )
                                Text(
                                    text = line.text.ifBlank { " " },
                                    style = MaterialTheme.typography.bodyLarge.copy(
                                        fontWeight = if (isCurrent) FontWeight.Bold else FontWeight.Normal,
                                        fontSize = 16.sp
                                    ),
                                    color = textColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .graphicsLayer {
                                            scaleX = scale
                                            scaleY = scale
                                            transformOrigin = TransformOrigin(0f, 0.5f)
                                        }
                                        .clickable { onSeekToLine(line.startTimeMs) }
                                )
                            }
                        }
                    }
                    !lyricsDocument.isSynced && lyricsDocument.rawText.isNotBlank() -> {
                        Text(
                            text = lyricsDocument.rawText,
                            style = MaterialTheme.typography.bodyMedium.copy(fontSize = 14.sp),
                            color = Color.White.copy(alpha = 0.85f),
                            maxLines = 6,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    else -> {
                        Box(
                            modifier = Modifier.fillMaxSize(),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = "No lyrics found",
                                style = MaterialTheme.typography.bodyMedium,
                                color = NocturnePalette.TextMuted
                            )
                        }
                    }
                }
            }
        }

        // Show lyrics / Show artwork button at bottom-left inside card
        Box(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .heightIn(min = 48.dp)
                .clickable(onClick = onToggleLyricsMode),
            contentAlignment = Alignment.CenterStart
        ) {
            Box(
                modifier = Modifier
                    .height(36.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.White.copy(alpha = 0.18f))
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = if (showLyricsInArtworkSpot) "Show artwork" else "Show lyrics",
                    style = MaterialTheme.typography.labelMedium.copy(fontWeight = FontWeight.Bold),
                    color = Color.White
                )
            }
        }
    }
}

@Composable
private fun ArtworkShowcaseStage(
    song: Song,
    smoothTransitions: Boolean,
    onSwipeNext: () -> Unit,
    onSwipePrevious: () -> Unit,
    onSwipeDownCollapse: () -> Unit
) {
    var dragX by remember { mutableFloatStateOf(0f) }
    var dragY by remember { mutableFloatStateOf(0f) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .pointerInput(song.id) {
                detectDragGestures(
                    onDragStart = {
                        dragX = 0f
                        dragY = 0f
                    },
                    onDrag = { change, dragAmount ->
                        change.consume()
                        dragX += dragAmount.x
                        dragY += dragAmount.y
                    },
                    onDragEnd = {
                        if (abs(dragX) > abs(dragY)) {
                            if (dragX < -110f) onSwipeNext()
                            else if (dragX > 110f) onSwipePrevious()
                        } else if (dragY > 140f) {
                            onSwipeDownCollapse()
                        }
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        val artShape = RoundedCornerShape(14.dp)
        if (smoothTransitions) {
            AnimatedContent(
                targetState = Triple(song.id, song.albumArtUri, song.customArtworkUpdatedAtMs),
                transitionSpec = {
                    fadeIn(tween(380)) togetherWith fadeOut(tween(280))
                },
                label = "artworkCrossfade"
            ) { targetArt ->
                ArtworkImage(
                    artworkUri = targetArt.second,
                    artworkKey = "${targetArt.first}_${targetArt.third}",
                    contentDescription = song.title,
                    shape = artShape,
                    seedTitle = song.album,
                    iconSize = 56.dp,
                    modifier = Modifier.fillMaxSize()
                )
            }
        } else {
            ArtworkImage(
                artworkUri = song.albumArtUri,
                artworkKey = "${song.id}_${song.customArtworkUpdatedAtMs}",
                contentDescription = song.title,
                shape = artShape,
                seedTitle = song.album,
                iconSize = 56.dp,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

@Composable
private fun NowPlayingQueueStage(
    queue: List<Song>,
    currentIndex: Int,
    isPlaying: Boolean,
    onSelectQueueIndex: (Int) -> Unit,
    onMoveQueueItem: (Int, Int) -> Unit,
    onRemoveQueueItem: (Int) -> Unit,
    onSaveQueueAsPlaylist: () -> Unit
) {
    val listState = rememberLazyListState()
    var draggedIndex by remember { mutableStateOf<Int?>(null) }
    var dragDeltaY by remember { mutableFloatStateOf(0f) }
    var rowHeightPx by remember { mutableIntStateOf(160) }

    // Intercept unconsumed vertical scroll delta so list scrolling never triggers bottom sheet dismissal
    val queueNestedScrollConnection = remember {
        object : NestedScrollConnection {
            override fun onPostScroll(
                consumed: Offset,
                available: Offset,
                source: NestedScrollSource
            ): Offset {
                return Offset(0f, available.y)
            }
        }
    }

    // Scroll to active song when queue opens
    LaunchedEffect(Unit) {
        if (currentIndex in queue.indices) {
            listState.scrollToItem((currentIndex - 1).coerceAtLeast(0))
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(14.dp)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "Playback Queue (${queue.size})",
                    style = MaterialTheme.typography.titleMedium,
                    color = NocturnePalette.TextPrimary
                )
                if (currentIndex >= 0) {
                    Text(
                        text = "Playing #${currentIndex + 1} • Drag handle to reorder",
                        style = MaterialTheme.typography.labelSmall,
                        color = NocturnePalette.TextMuted
                    )
                }
            }
            if (queue.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(NocturnePalette.EmeraldGlow.copy(alpha = 0.16f))
                        .clickable(onClick = onSaveQueueAsPlaylist)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.PlaylistAdd,
                        contentDescription = "Save Queue as Playlist",
                        tint = NocturnePalette.EmeraldGlow,
                        modifier = Modifier.size(16.dp)
                    )
                    Text(
                        text = "Save",
                        style = MaterialTheme.typography.labelMedium,
                        color = NocturnePalette.EmeraldGlow
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier
                .fillMaxSize()
                .nestedScroll(queueNestedScrollConnection)
        ) {
            itemsIndexed(
                items = queue,
                key = { idx, item -> "${item.id}_$idx" }
            ) { index, item ->
                val isCurrent = index == currentIndex
                val isDragging = draggedIndex == index
                val translationOffset = if (isDragging) dragDeltaY else 0f

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .onSizeChanged { if (it.height > 0) rowHeightPx = it.height }
                        .graphicsLayer {
                            translationY = translationOffset
                            if (isDragging) {
                                scaleX = 1.02f
                                scaleY = 1.02f
                            }
                        }
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            when {
                                isDragging -> Color.White.copy(alpha = 0.24f)
                                isCurrent -> Color.White.copy(alpha = 0.16f)
                                else -> Color.Transparent
                            }
                        )
                        .clickable { onSelectQueueIndex(index) }
                        .padding(horizontal = 10.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DragHandle,
                        contentDescription = "Drag to reorder",
                        tint = if (isDragging) Color.White else NocturnePalette.TextMuted,
                        modifier = Modifier
                            .size(28.dp)
                            .padding(end = 6.dp)
                            .pointerInput(index, queue.size) {
                                detectVerticalDragGestures(
                                    onDragStart = {
                                        draggedIndex = index
                                        dragDeltaY = 0f
                                    },
                                    onVerticalDrag = { change, dragAmount ->
                                        change.consume()
                                        dragDeltaY += dragAmount
                                        val activeIdx = draggedIndex ?: return@detectVerticalDragGestures
                                        val stepPx = rowHeightPx.coerceAtLeast(100).toFloat()
                                        if (dragDeltaY > stepPx * 0.7f && activeIdx + 1 < queue.size) {
                                            onMoveQueueItem(activeIdx, activeIdx + 1)
                                            draggedIndex = activeIdx + 1
                                            dragDeltaY -= stepPx
                                        } else if (dragDeltaY < -stepPx * 0.7f && activeIdx - 1 >= 0) {
                                            onMoveQueueItem(activeIdx, activeIdx - 1)
                                            draggedIndex = activeIdx - 1
                                            dragDeltaY += stepPx
                                        }
                                    },
                                    onDragEnd = {
                                        draggedIndex = null
                                        dragDeltaY = 0f
                                    },
                                    onDragCancel = {
                                        draggedIndex = null
                                        dragDeltaY = 0f
                                    }
                                )
                            }
                    )

                    if (isCurrent) {
                        NowPlayingEqualizerBars(
                            isPlaying = isPlaying,
                            color = Color.White,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                    } else {
                        Text(
                            text = "${index + 1}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = NocturnePalette.TextMuted,
                            modifier = Modifier.width(20.dp)
                        )
                        Spacer(modifier = Modifier.width(10.dp))
                    }

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = item.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = if (isCurrent) Color.White else NocturnePalette.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = item.artist,
                            style = MaterialTheme.typography.bodySmall,
                            color = NocturnePalette.TextSecondary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    if (index > 0) {
                        IconButton(
                            onClick = { onMoveQueueItem(index, index - 1) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(imageVector = Icons.Rounded.KeyboardArrowUp, contentDescription = "Move Up", tint = NocturnePalette.TextMuted, modifier = Modifier.size(18.dp))
                        }
                    }
                    if (index < queue.lastIndex) {
                        IconButton(
                            onClick = { onMoveQueueItem(index, index + 1) },
                            modifier = Modifier.size(28.dp)
                        ) {
                            Icon(imageVector = Icons.Rounded.KeyboardArrowUp, contentDescription = "Move Down", tint = NocturnePalette.TextMuted, modifier = Modifier.size(18.dp).scale(scaleX = 1f, scaleY = -1f))
                        }
                    }
                    IconButton(
                        onClick = { onRemoveQueueItem(index) },
                        modifier = Modifier.size(28.dp)
                    ) {
                        Icon(imageVector = Icons.Rounded.Close, contentDescription = "Remove from Queue", tint = NocturnePalette.TextMuted, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@Composable
internal fun NowPlayingScrubBar(
    durationMs: Long,
    fallbackPositionMs: Long,
    positionMsFlow: StateFlow<Long>?,
    onSeekTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
    abLoopStartMs: Long? = null,
    abLoopEndMs: Long? = null
) {
    val livePosMs = if (positionMsFlow != null) {
        positionMsFlow.collectAsStateWithLifecycle().value
    } else {
        fallbackPositionMs
    }
    Column(modifier = modifier.fillMaxWidth()) {
        var barWidth by remember { mutableStateOf(0) }
        var isScrubbing by remember { mutableStateOf(false) }
        var scrubFraction by remember { mutableFloatStateOf(0f) }

        val displayedFraction = if (isScrubbing) {
            scrubFraction
        } else if (durationMs > 0L) {
            (livePosMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
        } else {
            0f
        }
        val displayedPositionMs = if (isScrubbing) {
            (scrubFraction * durationMs).roundToLong()
        } else {
            livePosMs
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(32.dp)
                .onSizeChanged { barWidth = it.width }
                .pointerInput(durationMs) {
                    detectTapGestures(
                        onTap = { offset ->
                            if (barWidth > 0) {
                                val fraction = (offset.x / barWidth).coerceIn(0f, 1f)
                                onSeekTo((fraction * durationMs).roundToLong())
                            }
                        }
                    )
                }
                .pointerInput(durationMs) {
                    detectDragGestures(
                        onDragStart = { offset ->
                            isScrubbing = true
                            if (barWidth > 0) {
                                scrubFraction = (offset.x / barWidth).coerceIn(0f, 1f)
                            }
                        },
                        onDrag = { change, _ ->
                            change.consume()
                            if (barWidth > 0) {
                                scrubFraction = (change.position.x / barWidth).coerceIn(0f, 1f)
                            }
                        },
                        onDragEnd = {
                            isScrubbing = false
                            onSeekTo((scrubFraction * durationMs).roundToLong())
                        },
                        onDragCancel = {
                            isScrubbing = false
                        }
                    )
                },
            contentAlignment = Alignment.Center
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(3.dp)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(Color.White.copy(alpha = 0.14f))
            )
            if (durationMs > 0L && abLoopStartMs != null) {
                val aFrac = (abLoopStartMs.toFloat() / durationMs.toFloat()).coerceIn(0f, 1f)
                val bFrac = abLoopEndMs?.let { (it.toFloat() / durationMs.toFloat()).coerceIn(aFrac, 1f) }
                if (bFrac != null && bFrac > aFrac) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth(bFrac)
                            .height(5.dp)
                            .align(Alignment.CenterStart)
                    ) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth(if (bFrac > 0f) ((bFrac - aFrac) / bFrac).coerceIn(0f, 1f) else 0f)
                                .height(5.dp)
                                .align(Alignment.CenterEnd)
                                .clip(RoundedCornerShape(2.5.dp))
                                .background(NocturnePalette.EmeraldGlow.copy(alpha = 0.55f))
                        )
                    }
                }
            }
            Box(
                modifier = Modifier
                    .fillMaxWidth(displayedFraction.coerceIn(0f, 1f))
                    .height(3.dp)
                    .align(Alignment.CenterStart)
                    .clip(RoundedCornerShape(1.5.dp))
                    .background(Color.White)
            )
            Box(
                modifier = Modifier
                    .fillMaxWidth(displayedFraction.coerceIn(0f, 1f))
                    .height(3.dp)
                    .align(Alignment.CenterStart),
                contentAlignment = Alignment.CenterEnd
            ) {
                Box(
                    modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(Color.White)
                )
            }
        }

        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Text(
                text = TimeFormatUtils.formatDurationMillis(displayedPositionMs),
                style = MaterialTheme.typography.labelSmall,
                color = if (isScrubbing) Color.White else NocturnePalette.TextSecondary
            )
            Text(
                text = TimeFormatUtils.formatDurationMillis((durationMs - displayedPositionMs).coerceAtLeast(0L)),
                style = MaterialTheme.typography.labelSmall,
                color = NocturnePalette.TextMuted
            )
        }
    }
}
