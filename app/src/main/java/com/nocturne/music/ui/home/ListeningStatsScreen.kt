package com.nocturne.music.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nocturne.music.designsystem.LocalArtworkAtmosphere
import com.nocturne.music.designsystem.NocturnePalette
import com.nocturne.music.designsystem.liquidGlassPanel
import com.nocturne.music.designsystem.matteSurface
import com.nocturne.music.model.ListeningStats
import com.nocturne.music.model.Song
import com.nocturne.music.model.StatsPeriod
import com.nocturne.music.model.TimeFormatUtils
import com.nocturne.music.ui.components.ArtworkImage
import com.nocturne.music.ui.components.SectionHeader

@Composable
fun ListeningStatsScreen(
    stats: ListeningStats,
    selectedPeriod: StatsPeriod,
    onSelectPeriod: (StatsPeriod) -> Unit,
    onPlaySong: (Song) -> Unit,
    onOpenAlbum: (Long) -> Unit,
    onOpenArtist: (Long) -> Unit,
    onBack: () -> Unit,
    modifier: Modifier = Modifier
) {
    val atmosphere = LocalArtworkAtmosphere.current

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(NocturnePalette.AmoledBlack)
            .statusBarsPadding()
            .navigationBarsPadding()
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = NocturnePalette.TextPrimary
                )
            }
            Spacer(modifier = Modifier.width(6.dp))
            Text(
                text = "Listening Stats",
                style = MaterialTheme.typography.headlineLarge,
                color = NocturnePalette.TextPrimary
            )
        }

        // Period Filter Chips
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            StatsPeriod.entries.forEach { period ->
                val active = period == selectedPeriod
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(
                            if (active) atmosphere.primaryAccent else NocturnePalette.CharcoalElevated
                        )
                        .clickable { onSelectPeriod(period) }
                        .padding(vertical = 10.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = period.label,
                        style = MaterialTheme.typography.labelLarge.copy(fontWeight = FontWeight.SemiBold),
                        color = if (active) NocturnePalette.AmoledBlack else NocturnePalette.TextPrimary
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(10.dp))

        if (stats.totalPlayCount == 0) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(32.dp),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Rounded.BarChart,
                        contentDescription = null,
                        tint = atmosphere.primaryAccent,
                        modifier = Modifier.size(44.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "No playback activity in this period",
                        style = MaterialTheme.typography.titleLarge,
                        color = NocturnePalette.TextPrimary
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Text(
                        text = "Play tracks to see your listening time, top songs, albums, and artists.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = NocturnePalette.TextMuted
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(bottom = 120.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Summary tiles
                item {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 6.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        StatSummaryTile(
                            icon = Icons.Rounded.Headphones,
                            value = TimeFormatUtils.formatHumanReadableDuration(stats.totalListenedMs).ifBlank { "0m" },
                            label = "Listened",
                            accentColor = atmosphere.primaryAccent,
                            modifier = Modifier.weight(1f)
                        )
                        StatSummaryTile(
                            icon = Icons.Rounded.GraphicEq,
                            value = stats.totalPlayCount.toString(),
                            label = "Plays",
                            accentColor = NocturnePalette.EmeraldGlow,
                            modifier = Modifier.weight(1f)
                        )
                        StatSummaryTile(
                            icon = Icons.Rounded.MusicNote,
                            value = stats.uniqueSongsCount.toString(),
                            label = "Unique",
                            accentColor = NocturnePalette.WarmAmber,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                if (stats.topAlbums.isNotEmpty()) {
                    item {
                        SectionHeader(title = "Top Albums")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(stats.topAlbums, key = { "stat_alb_${it.albumId}" }) { albumStat ->
                                Column(
                                    modifier = Modifier
                                        .width(136.dp)
                                        .clip(RoundedCornerShape(14.dp))
                                        .matteSurface(RoundedCornerShape(14.dp))
                                        .clickable { onOpenAlbum(albumStat.albumId) }
                                        .padding(10.dp)
                                ) {
                                    ArtworkImage(
                                        artworkUri = albumStat.artworkUri,
                                        contentDescription = albumStat.title,
                                        shape = RoundedCornerShape(10.dp),
                                        seedTitle = albumStat.title,
                                        iconSize = 28.dp,
                                        modifier = Modifier.size(116.dp)
                                    )
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = albumStat.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = NocturnePalette.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${albumStat.playCount} plays • ${TimeFormatUtils.formatHumanReadableDuration(albumStat.listenedDurationMs)}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NocturnePalette.TextSecondary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                if (stats.topArtists.isNotEmpty()) {
                    item {
                        SectionHeader(title = "Top Artists")
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 20.dp),
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            items(stats.topArtists, key = { "stat_art_${it.artistId}" }) { artistStat ->
                                Column(
                                    modifier = Modifier
                                        .width(110.dp)
                                        .clickable { onOpenArtist(artistStat.artistId) },
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    ArtworkImage(
                                        artworkUri = artistStat.artworkUri,
                                        contentDescription = artistStat.name,
                                        shape = CircleShape,
                                        seedTitle = artistStat.name,
                                        iconSize = 28.dp,
                                        modifier = Modifier.size(84.dp)
                                    )
                                    Spacer(modifier = Modifier.height(6.dp))
                                    Text(
                                        text = artistStat.name,
                                        style = MaterialTheme.typography.labelLarge,
                                        color = NocturnePalette.TextPrimary,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = "${artistStat.playCount} plays",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = NocturnePalette.TextMuted
                                    )
                                }
                            }
                        }
                    }
                }

                if (stats.topSongs.isNotEmpty()) {
                    item {
                        SectionHeader(title = "Top Tracks")
                    }
                    itemsIndexed(stats.topSongs, key = { _, item -> "stat_song_${item.song.id}" }) { index, songStat ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp)
                                .matteSurface(RoundedCornerShape(14.dp))
                                .clickable { onPlaySong(songStat.song) }
                                .padding(12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "#${index + 1}",
                                style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.Bold),
                                color = if (index < 3) atmosphere.primaryAccent else NocturnePalette.TextMuted,
                                modifier = Modifier.width(34.dp)
                            )
                            ArtworkImage(
                                artworkUri = songStat.song.albumArtUri,
                                artworkKey = "${songStat.song.id}_${songStat.song.customArtworkUpdatedAtMs}",
                                contentDescription = songStat.song.title,
                                shape = RoundedCornerShape(8.dp),
                                seedTitle = songStat.song.album,
                                iconSize = 20.dp,
                                modifier = Modifier.size(46.dp)
                            )
                            Spacer(modifier = Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = songStat.song.title,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = NocturnePalette.TextPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = songStat.song.artist,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = NocturnePalette.TextSecondary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "${songStat.playCount}×",
                                    style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.Bold),
                                    color = atmosphere.primaryAccent
                                )
                                Text(
                                    text = TimeFormatUtils.formatHumanReadableDuration(songStat.listenedDurationMs),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = NocturnePalette.TextMuted
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun StatSummaryTile(
    icon: ImageVector,
    value: String,
    label: String,
    accentColor: Color,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .liquidGlassPanel(
                shape = RoundedCornerShape(16.dp),
                tintColor = accentColor,
                fillAlpha = 0.14f,
                borderAlpha = 0.28f
            )
            .padding(horizontal = 12.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Icon(icon, contentDescription = null, tint = accentColor, modifier = Modifier.size(18.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
            color = NocturnePalette.TextPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = NocturnePalette.TextSecondary
        )
    }
}
