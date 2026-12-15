package com.nocturne.music.library

import com.nocturne.music.model.Album
import com.nocturne.music.model.QuickPickItem
import com.nocturne.music.model.Song
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RecentQuickPicksTest {

    private fun song(
        id: Long,
        albumId: Long,
        albumTitle: String = "Album $albumId",
        lastPlayedAtMs: Long
    ) = Song(
        id = id,
        title = "Track $id",
        artist = "Artist",
        artistId = 1L,
        album = albumTitle,
        albumId = albumId,
        durationMs = 180_000L,
        filePath = "/storage/emulated/0/Music/$id.mp3",
        folderPath = "/storage/emulated/0/Music",
        folderName = "Music",
        contentUri = "content://media/external/audio/media/$id",
        albumArtUri = null,
        lastPlayedAtMs = lastPlayedAtMs
    )

    private fun album(id: Long, songs: List<Song>) = Album(
        id = id,
        title = "Album $id",
        artist = "Artist",
        artistId = 1L,
        year = 2024,
        songCount = songs.size,
        totalDurationMs = songs.sumOf { it.durationMs },
        albumArtUri = null,
        songs = songs
    )

    @Test
    fun `multi-track album songs collapse into one album tile showing last played song`() {
        val albumASongs = (1L..6L).map { id ->
            song(id = id, albumId = 100L, lastPlayedAtMs = id * 1_000L)
        }
        val singleSong = song(id = 7L, albumId = 200L, lastPlayedAtMs = 3_500L)
        val unplayedSong = song(id = 8L, albumId = 300L, lastPlayedAtMs = 0L)

        val albums = listOf(
            album(100L, albumASongs),
            album(200L, listOf(singleSong)),
            album(300L, listOf(unplayedSong))
        )

        val result = LibraryRepository.buildRecentQuickPicks(
            songs = albumASongs + singleSong + unplayedSong,
            albums = albums,
            limit = 8
        )

        assertEquals(2, result.size)

        val first = result[0]
        assertTrue(first is QuickPickItem.AlbumItem)
        first as QuickPickItem.AlbumItem
        assertEquals(100L, first.album.id)
        assertEquals(6L, first.lastPlayedSong.id)

        val second = result[1]
        assertTrue(second is QuickPickItem.SongItem)
        second as QuickPickItem.SongItem
        assertEquals(7L, second.song.id)
    }

    @Test
    fun `respects limit after album deduplication`() {
        val album1Songs = (1L..5L).map { id -> song(id, albumId = 1L, lastPlayedAtMs = 10_000L + id) }
        val singles = (10L..20L).map { id -> song(id, albumId = id, lastPlayedAtMs = id) }
        val albums = listOf(album(1L, album1Songs)) + singles.map { album(it.albumId, listOf(it)) }

        val result = LibraryRepository.buildRecentQuickPicks(
            songs = album1Songs + singles,
            albums = albums,
            limit = 8
        )

        assertEquals(8, result.size)
        assertTrue(result[0] is QuickPickItem.AlbumItem)
        assertEquals(7, result.drop(1).count { it is QuickPickItem.SongItem })
    }
}
