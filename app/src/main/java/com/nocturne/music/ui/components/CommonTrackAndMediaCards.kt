package com.nocturne.music.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nocturne.music.designsystem.LocalArtworkAtmosphere
import com.nocturne.music.designsystem.NocturnePalette
import com.nocturne.music.designsystem.liquidGlassPanel
import com.nocturne.music.designsystem.matteSurface
import com.nocturne.music.model.Album
import com.nocturne.music.model.Artist
import com.nocturne.music.model.Playlist
import com.nocturne.music.model.Song
import com.nocturne.music.model.TimeFormatUtils

@Composable
fun SectionHeader(
    title: String,
    subtitle: String? = null,
    actionLabel: String? = null,
    onActionClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val atmosphere = LocalArtworkAtmosphere.current
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                color = NocturnePalette.TextPrimary
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = NocturnePalette.TextSecondary
                )
            }
        }
        if (actionLabel != null && onActionClick != null) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(50))
                    .background(atmosphere.primaryAccent.copy(alpha = 0.14f))
                    .clickable(onClick = onActionClick)
                    .padding(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Text(
                    text = actionLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = atmosphere.primaryAccent
                )
            }
        }
    }
}

@Composable
fun SongRowItem(
    song: Song,
    isCurrentSong: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    onFavoriteClick: () -> Unit,
    onMoreClick: () -> Unit,
    modifier: Modifier = Modifier,
    trackIndexNumber: Int? = null,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    onLongClick: (() -> Unit)? = null
) {
    val atmosphere = LocalArtworkAtmosphere.current
    val rowShape = RoundedCornerShape(14.dp)

    val clickMod = if (onLongClick != null) {
        Modifier.combinedClickable(onClick = onClick, onLongClick = onLongClick)
    } else {
        Modifier.clickable(onClick = onClick)
    }

    val rowModifier = if (isSelected) {
        modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 3.dp)
            .liquidGlassPanel(
                shape = rowShape,
                tintColor = NocturnePalette.EmeraldGlow,
                fillAlpha = 0.20f,
                borderAlpha = 0.45f
            )
            .then(clickMod)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    } else if (isCurrentSong) {
        modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 3.dp)
            .liquidGlassPanel(
                shape = rowShape,
                tintColor = atmosphere.primaryAccent,
                fillAlpha = 0.14f,
                borderAlpha = 0.30f
            )
            .then(clickMod)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    } else {
        modifier
            .fillMaxWidth()
            .padding(horizontal = 14.dp, vertical = 2.dp)
            .clip(rowShape)
            .then(clickMod)
            .padding(horizontal = 12.dp, vertical = 10.dp)
    }

    Row(
        modifier = rowModifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (trackIndexNumber != null) {
            Box(
                modifier = Modifier.width(32.dp),
                contentAlignment = Alignment.CenterStart
            ) {
                if (isCurrentSong) {
                    NowPlayingEqualizerBars(
                        isPlaying = isPlaying,
                        color = atmosphere.primaryAccent,
                        modifier = Modifier.size(18.dp)
                    )
                } else {
                    Text(
                        text = trackIndexNumber.toString().padStart(2, '0'),
                        style = MaterialTheme.typography.labelSmall,
                        color = NocturnePalette.TextMuted
                    )
                }
            }
        } else {
            Box(contentAlignment = Alignment.Center) {
                ArtworkImage(
                    artworkUri = song.albumArtUri,
                    artworkKey = "${song.id}_${song.customArtworkUpdatedAtMs}",
                    contentDescription = song.title,
                    shape = RoundedCornerShape(10.dp),
                    seedTitle = song.album,
                    iconSize = 22.dp,
                    modifier = Modifier.size(50.dp)
                )
                if (isCurrentSong) {
                    Box(
                        modifier = Modifier
                            .size(50.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        NowPlayingEqualizerBars(
                            isPlaying = isPlaying,
                            color = atmosphere.primaryAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
            Spacer(modifier = Modifier.width(14.dp))
        }

        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = song.title,
                style = MaterialTheme.typography.titleMedium.copy(
                    fontWeight = if (isCurrentSong) FontWeight.SemiBold else FontWeight.Medium
                ),
                color = if (isCurrentSong) atmosphere.primaryAccent else NocturnePalette.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(modifier = Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${song.artist} • ${song.album}",
                    style = MaterialTheme.typography.bodyMedium,
                    color = NocturnePalette.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
            }
            Spacer(modifier = Modifier.height(3.dp))
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Text(
                    text = song.audioQualityBadge,
                    style = MaterialTheme.typography.labelSmall,
                    color = NocturnePalette.TextMuted
                )
                Text(
                    text = "•",
                    style = MaterialTheme.typography.labelSmall,
                    color = NocturnePalette.TextMuted
                )
                Text(
                    text = TimeFormatUtils.formatDurationMillis(song.durationMs),
                    style = MaterialTheme.typography.labelSmall,
                    color = NocturnePalette.TextSecondary
                )
            }
        }

        if (isSelectionMode) {
            Icon(
                imageVector = if (isSelected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
                contentDescription = if (isSelected) "Selected" else "Select Track",
                tint = if (isSelected) NocturnePalette.EmeraldGlow else NocturnePalette.TextMuted,
                modifier = Modifier
                    .padding(horizontal = 6.dp)
                    .size(24.dp)
            )
        } else {
            FavoriteButton(
                isFavorite = song.isFavorite,
                onClick = onFavoriteClick,
                iconSize = 19.dp,
                buttonSize = 36.dp,
                unfavoriteColor = NocturnePalette.TextMuted,
                modifier = Modifier
            )

            IconButton(
                onClick = onMoreClick,
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.MoreVert,
                    contentDescription = "Track Options",
                    tint = NocturnePalette.TextSecondary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
    }
}

@Composable
fun NowPlayingEqualizerBars(
    isPlaying: Boolean,
    color: Color,
    modifier: Modifier = Modifier
) {
    val bar1State = if (isPlaying) {
        val transition = rememberInfiniteTransition(label = "eqBars")
        transition.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(420, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "b1"
        )
    } else {
        rememberUpdatedState(0.30f)
    }

    val bar2State = if (isPlaying) {
        val transition = rememberInfiniteTransition(label = "eqBars2")
        transition.animateFloat(
            initialValue = 0.85f,
            targetValue = 0.25f,
            animationSpec = infiniteRepeatable(
                animation = tween(560, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "b2"
        )
    } else {
        rememberUpdatedState(0.55f)
    }

    val bar3State = if (isPlaying) {
        val transition = rememberInfiniteTransition(label = "eqBars3")
        transition.animateFloat(
            initialValue = 0.40f,
            targetValue = 1.0f,
            animationSpec = infiniteRepeatable(
                animation = tween(360, easing = FastOutSlowInEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "b3"
        )
    } else {
        rememberUpdatedState(0.35f)
    }

    Canvas(modifier = modifier) {
        val spacing = 2.5.dp.toPx()
        val barWidth = ((size.width - spacing * 2f) / 3f).coerceAtLeast(1f)
        val radius = CornerRadius(2.dp.toPx(), 2.dp.toPx())
        val fractions = floatArrayOf(bar1State.value, bar2State.value, bar3State.value)
        for (i in 0..2) {
            val barH = (size.height * fractions[i].coerceIn(0.2f, 1f)).coerceAtLeast(1f)
            val x = i * (barWidth + spacing)
            drawRoundRect(
                color = color,
                topLeft = Offset(x, size.height - barH),
                size = Size(barWidth, barH),
                cornerRadius = radius
            )
        }
    }
}

@Composable
fun AlbumArtworkCard(
    album: Album,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cardShape = RoundedCornerShape(16.dp)
    Column(
        modifier = modifier
            .background(color = NocturnePalette.ObsidianSurface, shape = cardShape)
            .border(width = 0.6.dp, color = NocturnePalette.GlassBorderHairline, shape = cardShape)
            .clickable(onClick = onClick)
            .padding(10.dp)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(12.dp))
        ) {
            ArtworkImage(
                artworkUri = album.albumArtUri,
                artworkKey = "album_${album.id}_${album.songs.maxOfOrNull { it.customArtworkUpdatedAtMs } ?: 0L}",
                contentDescription = album.title,
                shape = RoundedCornerShape(12.dp),
                seedTitle = album.title,
                iconSize = 42.dp,
                modifier = Modifier.fillMaxWidth().aspectRatio(1f)
            )
        }
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = album.title,
            style = MaterialTheme.typography.titleMedium,
            color = NocturnePalette.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Start,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = album.artist,
            style = MaterialTheme.typography.bodySmall,
            color = NocturnePalette.TextSecondary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Start,
            modifier = Modifier.fillMaxWidth()
        )
        Spacer(modifier = Modifier.height(2.dp))
        Text(
            text = if (album.year > 0) "${album.year} • ${album.songCount} tracks" else "${album.songCount} tracks",
            style = MaterialTheme.typography.labelSmall,
            color = NocturnePalette.TextMuted,
            maxLines = 1,
            textAlign = TextAlign.Start,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
fun ArtistArtworkCard(
    artist: Artist,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(10.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        ArtworkImage(
            artworkUri = artist.artworkUri,
            artworkKey = "artist_${artist.id}_${artist.songs.maxOfOrNull { it.customArtworkUpdatedAtMs } ?: 0L}",
            contentDescription = artist.name,
            shape = CircleShape,
            seedTitle = artist.name,
            iconSize = 36.dp,
            modifier = Modifier.size(104.dp)
        )
        Spacer(modifier = Modifier.height(10.dp))
        Text(
            text = artist.name,
            style = MaterialTheme.typography.titleMedium,
            color = NocturnePalette.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "${artist.albumCount} albums • ${artist.songCount} songs",
            style = MaterialTheme.typography.bodySmall,
            color = NocturnePalette.TextMuted,
            maxLines = 1
        )
    }
}

@Composable
fun PlaylistCard(
    playlist: Playlist,
    onClick: () -> Unit,
    onPlayClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(16.dp)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .matteSurface(shape = shape, surfaceColor = NocturnePalette.ObsidianSurface)
            .clickable(onClick = onClick)
            .padding(12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        ArtworkImage(
            artworkUri = playlist.coverArtUri,
            artworkKey = "playlist_${playlist.id}_${playlist.songs.maxOfOrNull { it.customArtworkUpdatedAtMs } ?: 0L}",
            contentDescription = playlist.name,
            shape = RoundedCornerShape(12.dp),
            seedTitle = playlist.name,
            iconSize = 28.dp,
            modifier = Modifier.size(64.dp)
        )
        Spacer(modifier = Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = playlist.name,
                style = MaterialTheme.typography.titleMedium,
                color = NocturnePalette.TextPrimary,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (playlist.description.isNotBlank()) {
                Text(
                    text = playlist.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = NocturnePalette.TextSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = "${playlist.songCount} tracks • ${TimeFormatUtils.formatHumanReadableDuration(playlist.totalDurationMs)}",
                style = MaterialTheme.typography.labelSmall,
                color = NocturnePalette.TextMuted
            )
        }
        IconButton(onClick = onPlayClick) {
            Icon(
                imageVector = Icons.Rounded.PlayArrow,
                contentDescription = "Play Playlist",
                tint = NocturnePalette.TextPrimary
            )
        }
    }
}
