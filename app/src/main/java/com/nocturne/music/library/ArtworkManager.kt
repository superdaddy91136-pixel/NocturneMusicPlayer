package com.nocturne.music.library

import android.content.Context
import android.graphics.Bitmap
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jaudiotagger.tag.images.ArtworkFactory
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ArtworkManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val audioTagWriter: AudioTagWriter
) {
    suspend fun saveCroppedArtworkToAppStorage(songId: Long, bitmap: Bitmap): String = withContext(Dispatchers.IO) {
        val artworkDir = File(context.filesDir, "artwork")
        if (!artworkDir.exists()) artworkDir.mkdirs()

        // Clean up any previous cropped artwork files for this song
        artworkDir.listFiles { _, name -> name.startsWith("${songId}_") }?.forEach { oldFile ->
            runCatching { oldFile.delete() }
        }

        val maxDim = 1000
        val scaled = if (bitmap.width > maxDim || bitmap.height > maxDim) {
            val scale = maxDim.toFloat() / maxOf(bitmap.width, bitmap.height)
            val targetW = (bitmap.width * scale).toInt().coerceAtLeast(1)
            val targetH = (bitmap.height * scale).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        } else bitmap

        val outFile = File(artworkDir, "${songId}_${System.currentTimeMillis()}.jpg")
        FileOutputStream(outFile).use { fos ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 90, fos)
        }
        outFile.absolutePath
    }

    suspend fun deleteSavedArtworkFilesForSong(songId: Long) = withContext(Dispatchers.IO) {
        val artworkDir = File(context.filesDir, "artwork")
        if (!artworkDir.exists()) return@withContext
        artworkDir.listFiles { _, name -> name.startsWith("${songId}_") }?.forEach { file ->
            runCatching { file.delete() }
        }
    }

    suspend fun writeArtworkToAudioFile(
        filePath: String,
        contentUriString: String,
        bitmap: Bitmap
    ): AudioFileWriteResult = withContext(Dispatchers.IO) {
        val maxDim = 1000
        val scaled = if (bitmap.width > maxDim || bitmap.height > maxDim) {
            val scale = maxDim.toFloat() / maxOf(bitmap.width, bitmap.height)
            val targetW = (bitmap.width * scale).toInt().coerceAtLeast(1)
            val targetH = (bitmap.height * scale).toInt().coerceAtLeast(1)
            Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
        } else bitmap

        val stream = ByteArrayOutputStream()
        scaled.compress(Bitmap.CompressFormat.JPEG, 90, stream)
        val imageData = stream.toByteArray()

        audioTagWriter.mutateAudioFileWithJAudioTagger(
            filePath = filePath,
            contentUriString = contentUriString
        ) { audioFile ->
            val tag = audioFile.tagOrCreateAndSetDefault
            val artwork = ArtworkFactory.getNew()
            artwork.binaryData = imageData
            artwork.mimeType = "image/jpeg"
            tag.deleteArtworkField()
            tag.setField(artwork)
            audioFile.commit()
        }
    }
}
