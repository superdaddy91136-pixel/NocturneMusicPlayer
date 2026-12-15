package com.nocturne.music.library

import android.app.RecoverableSecurityException
import android.content.Context
import android.content.IntentSender
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jaudiotagger.audio.AudioFile
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

sealed interface AudioFileWriteResult {
    data object Success : AudioFileWriteResult
    data class RequiresWritePermission(val intentSender: IntentSender) : AudioFileWriteResult
    data class Failure(val reason: String) : AudioFileWriteResult
}

@Singleton
class AudioTagWriter @Inject constructor(
    @ApplicationContext private val context: Context
) {
    /**
     * Writes editable ID3/Vorbis/MP4 metadata fields back into the underlying audio file.
     * Supports direct file writes as well as Android 10/11+ MediaStore write-request flows.
     */
    suspend fun writeAudioTags(
        filePath: String,
        contentUriString: String,
        title: String,
        artist: String,
        album: String,
        genre: String,
        year: Int?
    ): AudioFileWriteResult = mutateAudioFileWithJAudioTagger(
        filePath = filePath,
        contentUriString = contentUriString
    ) { audioFile ->
        val tag = audioFile.tagOrCreateAndSetDefault
        if (title.isNotBlank()) tag.setField(FieldKey.TITLE, title.trim())
        if (artist.isNotBlank()) tag.setField(FieldKey.ARTIST, artist.trim())
        if (album.isNotBlank()) tag.setField(FieldKey.ALBUM, album.trim())
        if (genre.isNotBlank()) tag.setField(FieldKey.GENRE, genre.trim()) else runCatching { tag.deleteField(FieldKey.GENRE) }
        if (year != null && year > 0) tag.setField(FieldKey.YEAR, year.toString()) else runCatching { tag.deleteField(FieldKey.YEAR) }
        audioFile.commit()
    }

    /**
     * Copies an audio file to cacheDir, applies [mutator] via jaudiotagger, and writes
     * the updated file back via direct file I/O or ContentResolver with Scoped Storage handling.
     */
    suspend fun mutateAudioFileWithJAudioTagger(
        filePath: String,
        contentUriString: String,
        mutator: (AudioFile) -> Unit
    ): AudioFileWriteResult = withContext(Dispatchers.IO) {
        val originalFile = filePath.takeIf { it.isNotBlank() }?.let(::File)
        val contentUri = contentUriString.takeIf { it.isNotBlank() }?.let(Uri::parse)

        val ext = originalFile?.extension?.takeIf { it.isNotBlank() } ?: "mp3"
        val tempFile = File.createTempFile("nocturne_tag_edit_", ".$ext", context.cacheDir)

        try {
            val copiedInput = when {
                originalFile != null && originalFile.exists() && originalFile.canRead() -> {
                    originalFile.copyTo(tempFile, overwrite = true)
                    true
                }
                contentUri != null -> {
                    context.contentResolver.openInputStream(contentUri)?.use { input ->
                        FileOutputStream(tempFile).use { output -> input.copyTo(output) }
                        true
                    } ?: false
                }
                else -> false
            }

            if (!copiedInput || !tempFile.exists() || tempFile.length() == 0L) {
                return@withContext AudioFileWriteResult.Failure("Source audio file could not be read")
            }

            val audioFile = AudioFileIO.read(tempFile)
            mutator(audioFile)

            // Prefer ContentResolver URI on Android 10+ so Scoped Storage grants work reliably,
            // or fall back to direct file copy when writable.
            if (contentUri != null) {
                try {
                    val pfd = context.contentResolver.openFileDescriptor(contentUri, "rwt")
                        ?: context.contentResolver.openFileDescriptor(contentUri, "rw")
                    if (pfd != null) {
                        pfd.use { descriptor ->
                            FileOutputStream(descriptor.fileDescriptor).use { out ->
                                out.channel.truncate(0L)
                                FileInputStream(tempFile).use { input -> input.copyTo(out) }
                                out.flush()
                            }
                        }
                        if (originalFile != null && originalFile.exists()) {
                            MediaScannerConnection.scanFile(context, arrayOf(originalFile.absolutePath), null, null)
                        }
                        return@withContext AudioFileWriteResult.Success
                    }
                } catch (sec: SecurityException) {
                    val directOk = tryDirectFileOverwrite(originalFile, tempFile)
                    if (directOk) return@withContext AudioFileWriteResult.Success

                    resolveWritePermissionIntentSender(contentUri, sec)?.let { sender ->
                        return@withContext AudioFileWriteResult.RequiresWritePermission(sender)
                    }
                    return@withContext AudioFileWriteResult.Failure(sec.message ?: "Write permission denied")
                } catch (_: Throwable) {
                    // Fall through to direct file write attempt if FileDescriptor "rwt" is unsupported
                }
            }

            if (tryDirectFileOverwrite(originalFile, tempFile)) {
                return@withContext AudioFileWriteResult.Success
            }

            if (contentUri != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                resolveWritePermissionIntentSender(contentUri, null)?.let { sender ->
                    return@withContext AudioFileWriteResult.RequiresWritePermission(sender)
                }
            }

            AudioFileWriteResult.Failure("Audio file is not writable on this storage volume")
        } catch (t: Throwable) {
            AudioFileWriteResult.Failure(t.message ?: "Failed to update audio tags")
        } finally {
            runCatching { tempFile.delete() }
        }
    }

    private fun tryDirectFileOverwrite(originalFile: File?, mutatedTempFile: File): Boolean {
        if (originalFile == null || !originalFile.exists() || !originalFile.canWrite()) return false
        mutatedTempFile.copyTo(originalFile, overwrite = true)
        MediaScannerConnection.scanFile(context, arrayOf(originalFile.absolutePath), null, null)
        return true
    }

    private fun resolveWritePermissionIntentSender(
        contentUri: Uri,
        securityException: SecurityException?
    ): IntentSender? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            return runCatching {
                MediaStore.createWriteRequest(context.contentResolver, listOf(contentUri)).intentSender
            }.getOrNull()
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q && securityException is RecoverableSecurityException) {
            return securityException.userAction.actionIntent.intentSender
        }
        return null
    }
}
