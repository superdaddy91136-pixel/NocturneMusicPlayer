package com.nocturne.music.ui.home

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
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
import androidx.compose.material.icons.rounded.Album
import androidx.compose.material.icons.rounded.Person
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.foundation.BorderStroke
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nocturne.music.designsystem.LocalArtworkAtmosphere
import com.nocturne.music.designsystem.NocturnePalette
import com.nocturne.music.designsystem.liquidGlassPanel
import com.nocturne.music.designsystem.matteSurface
import com.nocturne.music.model.Artist
import com.nocturne.music.model.Genre
import com.nocturne.music.model.QuickPickItem
import com.nocturne.music.model.Song
import com.nocturne.music.model.UserSettings
import com.nocturne.music.ui.components.ArtistArtworkCard
import com.nocturne.music.ui.components.ArtworkImage
import com.nocturne.music.ui.components.SectionHeader

@Composable
fun HomeScreen(
    allSongs: List<Song>,
    recentlyPlayed: List<Song>,
    recentQuickPicks: List<QuickPickItem>,
    recentlyAdded: List<Song>,
    mostPlayed: List<Song>,
    favoriteSongs: List<Song>,
    favoriteArtists: List<Artist>,
    artists: List<Artist>,
    genres: List<Genre>,
    currentSong: Song?,
    isPlaying: Boolean,
    isScanning: Boolean,
    userSettings: UserSettings,
    onPlaySongs: (List<Song>, Int, Boolean) -> Unit,
    onOpenAlbum: (Long) -> Unit,
    onOpenArtist: (Long) -> Unit,
    onToggleSongFavorite: (Song) -> Unit,
    onOpenTrackContext: (Song) -> Unit,
    onRescanLibrary: () -> Unit,
    onOpenRecents: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenProfile: () -> Unit,
    onOpenBackup: () -> Unit,
    modifier: Modifier = Modifier
) {
    val atmosphere = LocalArtworkAtmosphere.current

    val madeForYouSongs = remember(mostPlayed, allSongs) {
        val topPlayedArtists = mostPlayed.take(5).map { it.artistId }.toSet()
        val topPlayedGenres = mostPlayed.take(5).map { it.genre }.toSet()
        val similar = allSongs.filter { it.artistId in topPlayedArtists || it.genre in topPlayedGenres }
        (mostPlayed + similar).distinctBy { it.id }.take(15)
    }

    val validGenres = remember(genres) {
        genres.filter { it.songCount >= 4 }
    }

    val quickPickRows = remember(recentQuickPicks) {
        recentQuickPicks.take(8).chunked(2)
    }

    val topMostPlayed = remember(mostPlayed) {
        mostPlayed.take(15)
    }

    val topRecentlyAdded = remember(recentlyAdded) {
        recentlyAdded.take(15)
    }

    val topArtists = remember(artists, mostPlayed) {
        val playCountByArtist = mostPlayed.groupingBy { it.artistId }.eachCount()
        artists.sortedByDescending { artist ->
            (playCountByArtist[artist.id] ?: 0) * 10 + artist.songCount
        }.take(15)
    }

    LazyColumn(
        modifier = modifier
            .fillMaxSize()
            .statusBarsPadding(),
        contentPadding = PaddingValues(bottom = 150.dp)
    ) {
        // 1. Top Header Bar with Profile Menu (top-left) & Rescan (top-right)
        item {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                // Profile Avatar with Dropdown Menu
                Box {
                    Box(
                        modifier = Modifier
                            .size(42.dp)
                            .clip(CircleShape)
                            .background(atmosphere.primaryAccent.copy(alpha = 0.2f))
                            .clickable { onOpenProfile() },
                        contentAlignment = Alignment.Center
                    ) {
                        if (userSettings.profilePictureUri != null) {
                            coil.compose.AsyncImage(
                                model = userSettings.profilePictureUri,
                                contentDescription = "Profile Picture",
                                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Rounded.Person,
                                contentDescription = "Profile Menu",
                                tint = atmosphere.primaryAccent,
                                modifier = Modifier.size(24.dp)
                            )
                        }
                    }
                }

                // Rescan Button
                IconButton(
                    onClick = onRescanLibrary,
                    modifier = Modifier
                        .size(42.dp)
                        .matteSurface(CircleShape)
                ) {
                    if (isScanning) {
                        CircularProgressIndicator(
                            color = atmosphere.primaryAccent,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Rescan Local Storage",
                            tint = NocturnePalette.TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }

        // Empty library state
        if (allSongs.isEmpty()) {
            item {
                EmptyLibraryWelcomeCard(
                    isScanning = isScanning,
                    onRescanClick = onRescanLibrary,
                    modifier = Modifier.padding(horizontal = 20.dp, vertical = 20.dp)
                )
            }
        }

        // 2. Recently Played Grid (4 rows x 2 columns = 8 cards) - Header text removed completely
        if (quickPickRows.isNotEmpty()) {
            item { Spacer(modifier = Modifier.height(4.dp)) }
            items(
                items = quickPickRows,
                key = { row -> row.joinToString("_") { it.key } }
            ) { rowItems ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    rowItems.forEach { item ->
                        val isCurrent = when (item) {
                            is QuickPickItem.AlbumItem -> currentSong?.albumId == item.album.id
                            is QuickPickItem.SongItem -> currentSong?.id == item.song.id
                        }
                        QuickPickCard(
                            item = item,
                            isCurrent = isCurrent,
                            isPlaying = isPlaying,
                            onClick = {
                                when (item) {
                                    is QuickPickItem.AlbumItem -> onOpenAlbum(item.album.id)
                                    is QuickPickItem.SongItem -> {
                                        val globalIdx = recentlyPlayed.indexOf(item.song)
                                        if (globalIdx >= 0) {
                                            onPlaySongs(recentlyPlayed, globalIdx, false)
                                        } else {
                                            onPlaySongs(listOf(item.song), 0, false)
                                        }
                                    }
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (rowItems.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
            item { Spacer(modifier = Modifier.height(18.dp)) }
        }

        // 3. "Made for You" (Horizontally scrolling square cards)
        if (madeForYouSongs.isNotEmpty()) {
            item {
                SectionHeader(title = "Made for You")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    itemsIndexed(madeForYouSongs, key = { _, s -> "mfy_${s.id}" }) { idx, song ->
                        TrackArtworkSquareCard(
                            song = song,
                            onClick = { onPlaySongs(madeForYouSongs, idx, false) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(18.dp))
            }
        }

        // 4. "Most Played" (Horizontally scrolling square cards)
        if (topMostPlayed.isNotEmpty()) {
            item {
                SectionHeader(title = "Most Played")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    itemsIndexed(topMostPlayed, key = { _, s -> "most_${s.id}" }) { idx, song ->
                        TrackArtworkSquareCard(
                            song = song,
                            onClick = { onPlaySongs(mostPlayed, idx, false) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(18.dp))
            }
        }

        // 5. "Recently Added" (Horizontally scrolling square cards)
        if (topRecentlyAdded.isNotEmpty()) {
            item {
                SectionHeader(title = "Recently Added")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    itemsIndexed(topRecentlyAdded, key = { _, s -> "added_${s.id}" }) { idx, song ->
                        TrackArtworkSquareCard(
                            song = song,
                            onClick = { onPlaySongs(recentlyAdded, idx, false) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(18.dp))
            }
        }

        // 6. Genre Sections (one row per genre, >= 4 songs)
        validGenres.forEach { genre ->
            item(key = "genre_sec_${genre.name}") {
                SectionHeader(title = genre.name)
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp)
                ) {
                    itemsIndexed(genre.songs, key = { _, s -> "genre_${genre.name}_${s.id}" }) { idx, song ->
                        TrackArtworkSquareCard(
                            song = song,
                            onClick = { onPlaySongs(genre.songs, idx, false) }
                        )
                    }
                }
                Spacer(modifier = Modifier.height(18.dp))
            }
        }

        // 7. "Artists You Love"
        if (topArtists.isNotEmpty()) {
            item {
                SectionHeader(title = "Artists You Love")
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 20.dp),
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(topArtists, key = { "top_artist_${it.id}" }) { artist ->
                        ArtistArtworkCard(
                            artist = artist,
                            onClick = { onOpenArtist(artist.id) },
                            modifier = Modifier.width(130.dp)
                        )
                    }
                }
                Spacer(modifier = Modifier.height(18.dp))
            }
        }
    }
}

@Composable
private fun CompactEqualizerBars(
    isPlaying: Boolean,
    modifier: Modifier = Modifier
) {
    val bar1State = if (isPlaying) {
        val infiniteTransition = rememberInfiniteTransition(label = "compact_eq_1")
        infiniteTransition.animateFloat(
            initialValue = 0.25f,
            targetValue = 0.95f,
            animationSpec = infiniteRepeatable(
                animation = tween(420, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "bar1"
        )
    } else {
        rememberUpdatedState(0.35f)
    }

    val bar2State = if (isPlaying) {
        val infiniteTransition = rememberInfiniteTransition(label = "compact_eq_2")
        infiniteTransition.animateFloat(
            initialValue = 0.90f,
            targetValue = 0.30f,
            animationSpec = infiniteRepeatable(
                animation = tween(360, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "bar2"
        )
    } else {
        rememberUpdatedState(0.65f)
    }

    val bar3State = if (isPlaying) {
        val infiniteTransition = rememberInfiniteTransition(label = "compact_eq_3")
        infiniteTransition.animateFloat(
            initialValue = 0.35f,
            targetValue = 0.85f,
            animationSpec = infiniteRepeatable(
                animation = tween(480, easing = LinearEasing),
                repeatMode = RepeatMode.Reverse
            ),
            label = "bar3"
        )
    } else {
        rememberUpdatedState(0.45f)
    }

    val gradient = remember {
        Brush.verticalGradient(
            colors = listOf(
                NocturnePalette.LiquidCyan,
                NocturnePalette.EmeraldGlow
            )
        )
    }

    Canvas(modifier = modifier.width(11.5.dp)) {
        val barW = 2.5.dp.toPx()
        val gap = 2.dp.toPx()
        val radius = CornerRadius(1.dp.toPx(), 1.dp.toPx())
        val fractions = floatArrayOf(bar1State.value, bar2State.value, bar3State.value)
        for (i in 0..2) {
            val barH = (size.height * fractions[i]).coerceAtLeast(1f)
            val x = i * (barW + gap)
            drawRoundRect(
                brush = gradient,
                topLeft = Offset(x, size.height - barH),
                size = Size(barW, barH),
                cornerRadius = radius
            )
        }
    }
}

@Composable
private fun QuickPickCard(
    item: QuickPickItem,
    isCurrent: Boolean,
    isPlaying: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val artworkUri: String?
    val artworkKey: String
    val seedTitle: String
    val contentDesc: String
    when (item) {
        is QuickPickItem.AlbumItem -> {
            artworkUri = item.lastPlayedSong.albumArtUri ?: item.album.albumArtUri
            artworkKey = "${item.lastPlayedSong.id}_${item.lastPlayedSong.customArtworkUpdatedAtMs}"
            seedTitle = item.album.title
            contentDesc = item.album.title
        }
        is QuickPickItem.SongItem -> {
            artworkUri = item.song.albumArtUri
            artworkKey = "${item.song.id}_${item.song.customArtworkUpdatedAtMs}"
            seedTitle = item.song.album
            contentDesc = item.song.title
        }
    }

    Box(
        modifier = modifier
            .height(64.dp)
            .clip(RoundedCornerShape(10.dp))
            .matteSurface(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier.fillMaxSize(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            ArtworkImage(
                artworkUri = artworkUri,
                artworkKey = artworkKey,
                contentDescription = contentDesc,
                shape = RoundedCornerShape(topStart = 10.dp, bottomStart = 10.dp),
                seedTitle = seedTitle,
                iconSize = 24.dp,
                modifier = Modifier.size(64.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            when (item) {
                is QuickPickItem.AlbumItem -> {
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = if (isCurrent) 26.dp else 12.dp)
                    ) {
                        Text(
                            text = item.album.title,
                            style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                            color = if (isCurrent) NocturnePalette.EmeraldGlow else NocturnePalette.TextPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(modifier = Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(
                                imageVector = Icons.Rounded.Album,
                                contentDescription = null,
                                tint = NocturnePalette.TextMuted,
                                modifier = Modifier.size(12.dp)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(
                                text = item.lastPlayedSong.title,
                                style = MaterialTheme.typography.bodySmall,
                                color = NocturnePalette.TextSecondary,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                is QuickPickItem.SongItem -> {
                    Text(
                        text = item.song.title,
                        style = MaterialTheme.typography.titleSmall.copy(fontWeight = FontWeight.SemiBold),
                        color = if (isCurrent) NocturnePalette.EmeraldGlow else NocturnePalette.TextPrimary,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier
                            .weight(1f)
                            .padding(end = if (isCurrent) 26.dp else 12.dp)
                    )
                }
            }
        }

        if (isCurrent) {
            CompactEqualizerBars(
                isPlaying = isPlaying,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 10.dp)
                    .height(13.dp)
            )
        }
    }
}

@Composable
private fun TrackArtworkSquareCard(
    song: Song,
    onClick: () -> Unit
) {
    Column(
        modifier = Modifier
            .width(142.dp)
            .clickable(onClick = onClick)
    ) {
        Box(
            modifier = Modifier
                .size(142.dp)
                .clip(RoundedCornerShape(14.dp))
        ) {
            ArtworkImage(
                artworkUri = song.albumArtUri,
                artworkKey = "${song.id}_${song.customArtworkUpdatedAtMs}",
                contentDescription = song.title,
                shape = RoundedCornerShape(14.dp),
                seedTitle = song.album,
                iconSize = 36.dp,
                modifier = Modifier.fillMaxSize()
            )
        }
        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = song.title,
            style = MaterialTheme.typography.titleSmall.copy(color = NocturnePalette.TextPrimary),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Start,
            modifier = Modifier.fillMaxWidth()
        )
        Text(
            text = song.artist,
            style = MaterialTheme.typography.bodySmall,
            color = NocturnePalette.TextMuted,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Start,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun EmptyLibraryWelcomeCard(
    isScanning: Boolean,
    onRescanClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val atmosphere = LocalArtworkAtmosphere.current
    Column(
        modifier = modifier
            .fillMaxWidth()
            .liquidGlassPanel(
                shape = RoundedCornerShape(22.dp),
                tintColor = atmosphere.primaryAccent,
                fillAlpha = 0.12f,
                borderAlpha = 0.26f
            )
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            text = if (isScanning) "Scanning Device Audio Storage…" else "Your Offline Library Is Empty",
            style = MaterialTheme.typography.headlineMedium,
            color = NocturnePalette.TextPrimary
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(
            text = "Place MP3, FLAC, WAV, OGG, or M4A audio files in your device's Music folder and tap Scan Library below.",
            style = MaterialTheme.typography.bodyMedium,
            color = NocturnePalette.TextSecondary
        )
        Spacer(modifier = Modifier.height(16.dp))
        Box(
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(atmosphere.primaryAccent)
                .clickable(enabled = !isScanning, onClick = onRescanClick)
                .padding(horizontal = 20.dp, vertical = 12.dp)
        ) {
            Text(
                text = if (isScanning) "Scanning…" else "Scan Device Music Now",
                style = MaterialTheme.typography.labelLarge,
                color = NocturnePalette.AmoledBlack
            )
        }
    }
}
