package com.nocturne.music

import com.nocturne.music.library.LibraryRepository
import com.nocturne.music.lyrics.LyricsRepository
import com.nocturne.music.model.ListeningHistoryEntry
import com.nocturne.music.model.LyricsDocument
import com.nocturne.music.model.LyricsLine
import com.nocturne.music.model.LyricsSource
import com.nocturne.music.model.LyricsWord
import com.nocturne.music.model.MusicFolder
import com.nocturne.music.model.SmartPlaylistType
import com.nocturne.music.model.Song
import com.nocturne.music.model.StatsPeriod
import com.nocturne.music.playback.QueueManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class Phase4FeaturesTest {

    private fun testSong(
        id: Long,
        title: String = "Track $id",
        albumId: Long = 10L,
        artistId: Long = 20L,
        durationMs: Long = 180_000L,
        playCount: Int = 0,
        lastPlayedAtMs: Long = 0L,
        isFavorite: Boolean = false,
        sampleRateHz: Int = 44100,
        bitrateKbps: Int = 320,
        filePath: String = "/storage/emulated/0/Music/track_$id.mp3",
        folderPath: String = "/storage/emulated/0/Music"
    ) = Song(
        id = id,
        title = title,
        artist = "Artist $artistId",
        artistId = artistId,
        album = "Album $albumId",
        albumId = albumId,
        durationMs = durationMs,
        sampleRateHz = sampleRateHz,
        bitrateKbps = bitrateKbps,
        filePath = filePath,
        folderPath = folderPath,
        folderName = folderPath.substringAfterLast('/'),
        contentUri = "content://media/external/audio/media/$id",
        albumArtUri = null,
        isFavorite = isFavorite,
        playCount = playCount,
        lastPlayedAtMs = lastPlayedAtMs
    )

    @Test
    fun `smart playlists group hi-res, most played, and forgotten favorites`() {
        val songs = listOf(
            testSong(1L, playCount = 12, lastPlayedAtMs = 10_000L, sampleRateHz = 96000, filePath = "/m/1.flac"),
            testSong(2L, isFavorite = true, playCount = 1, lastPlayedAtMs = 1_000L),
            testSong(3L, isFavorite = true, playCount = 5, lastPlayedAtMs = 9_000L)
        )

        val smartPlaylists = LibraryRepository.buildSmartPlaylists(songs)
        val byType = smartPlaylists.associateBy { it.type }

        assertEquals(listOf(1L, 3L, 2L), byType[SmartPlaylistType.MOST_PLAYED]?.songs?.map { it.id })
        assertEquals(1L, byType[SmartPlaylistType.HIRES_LOSSLESS]?.songs?.firstOrNull()?.id)
        assertEquals(listOf(2L, 3L), byType[SmartPlaylistType.FORGOTTEN_FAVORITES]?.songs?.map { it.id })
    }

    @Test
    fun `listening stats aggregates period window and top entities`() {
        val now = 100L * 24L * 60L * 60L * 1000L
        val songA = testSong(1L, albumId = 100L, artistId = 200L)
        val songB = testSong(2L, albumId = 101L, artistId = 201L)
        val history = listOf(
            ListeningHistoryEntry(1L, songA, playedAtMs = now - 1_000L, listenedDurationMs = 90_000L),
            ListeningHistoryEntry(2L, songA, playedAtMs = now - 2_000L, listenedDurationMs = 60_000L),
            ListeningHistoryEntry(3L, songB, playedAtMs = now - 40L * 24L * 60L * 60L * 1000L, listenedDurationMs = 120_000L)
        )

        val weekly = LibraryRepository.computeListeningStats(history, StatsPeriod.THIS_WEEK, nowMs = now)
        assertEquals(2, weekly.totalPlayCount)
        assertEquals(150_000L, weekly.totalListenedMs)
        assertEquals(1, weekly.uniqueSongsCount)
        assertEquals(1L, weekly.topSongs.first().song.id)

        val allTime = LibraryRepository.computeListeningStats(history, StatsPeriod.ALL_TIME, nowMs = now)
        assertEquals(3, allTime.totalPlayCount)
        assertEquals(270_000L, allTime.totalListenedMs)
        assertEquals(2, allTime.topArtists.size)
    }

    @Test
    fun `folder tree builds navigable hierarchy and excludes flagged directories`() {
        val rockSong = testSong(1L, folderPath = "/storage/emulated/0/Music/Rock")
        val jazzSong = testSong(2L, folderPath = "/storage/emulated/0/Music/Jazz/Live")
        val folders = listOf(
            MusicFolder("/storage/emulated/0/Music/Rock", "Rock", 1, 180_000L, false, listOf(rockSong)),
            MusicFolder("/storage/emulated/0/Music/Jazz/Live", "Live", 1, 180_000L, false, listOf(jazzSong)),
            MusicFolder("/storage/emulated/0/Music/Ring", "Ring", 0, 0L, true, emptyList())
        )

        val root = LibraryRepository.buildFolderTreeSnapshot(folders, currentPath = null)
        assertEquals("/storage/emulated/0/Music", root.currentPath)
        assertNull(root.parentPath)
        assertEquals(listOf("Jazz", "Rock", "Ring"), root.subfolders.map { it.name })
        assertEquals(2, root.recursiveSongs.size)

        val jazz = LibraryRepository.buildFolderTreeSnapshot(folders, currentPath = "/storage/emulated/0/Music/Jazz")
        assertEquals("/storage/emulated/0/Music", jazz.parentPath)
        assertEquals(listOf("Live"), jazz.subfolders.map { it.name })
    }

    @Test
    fun `exportable lrc formats metadata headers, standard lines, and word karaoke tags`() {
        val song = testSong(1L, title = "Midnight")
        val doc = LyricsDocument(
            songId = 1L,
            isSynced = true,
            hasWordSync = true,
            source = LyricsSource.LOCAL_LRC,
            offsetMs = 250L,
            lines = listOf(
                LyricsLine(
                    index = 0,
                    startTimeMs = 12_340L,
                    endTimeMs = 16_000L,
                    text = "Hello world",
                    words = listOf(
                        LyricsWord("Hello", 12_340L, 13_000L),
                        LyricsWord("world", 13_100L, 14_500L)
                    )
                )
            ),
            rawText = "[00:12.34]Hello world"
        )

        val exported = LyricsRepository.formatExportableLrcContent(song, doc)
        assertTrue(exported.contains("[ti:Midnight]"))
        assertTrue(exported.contains("[offset:250]"))
        assertTrue(exported.contains("[00:12.34]<00:12.34>Hello <00:13.10>world"))
    }

    @Test
    fun `queue manager batch playNext and addAllToQueue maintain expected ordering`() {
        val queue = QueueManager()
        val s1 = testSong(1L)
        val s2 = testSong(2L)
        val s3 = testSong(3L)
        val s4 = testSong(4L)

        queue.setQueue(listOf(s1, s2), startIndex = 0, shuffle = false)
        queue.playAllNext(listOf(s3, s4))
        assertEquals(listOf(1L, 3L, 4L, 2L), queue.currentQueue.map { it.id })

        queue.addAllToQueue(listOf(testSong(5L)))
        assertEquals(listOf(1L, 3L, 4L, 2L, 5L), queue.currentQueue.map { it.id })
    }
}
