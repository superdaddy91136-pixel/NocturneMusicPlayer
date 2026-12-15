package com.nocturne.music.playback

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.util.Size
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.DrawableResult
import coil.fetch.FetchResult
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.request.Options
import coil.size.pxOrElse
import kotlinx.coroutines.CancellationException
import okio.Buffer

class AudioArtworkFetcher(
    private val uri: Uri,
    private val context: Context,
    private val targetSize: coil.size.Size
) : Fetcher {

    override suspend fun fetch(): FetchResult? {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                try {
                    val width = targetSize.width.pxOrElse { 800 }.coerceIn(64, 1000)
                    val height = targetSize.height.pxOrElse { 800 }.coerceIn(64, 1000)
                    val bitmap = context.contentResolver.loadThumbnail(uri, Size(width, height), null)
                    return DrawableResult(
                        drawable = BitmapDrawable(context.resources, bitmap),
                        isSampled = true,
                        dataSource = DataSource.DISK
                    )
                } catch (ce: CancellationException) {
                    throw ce
                } catch (_: Exception) {
                    // Fallback to MediaMetadataRetriever if loadThumbnail fails
                }
            }

            val retriever = MediaMetadataRetriever()
            val picture = try {
                retriever.setDataSource(context, uri)
                retriever.embeddedPicture
            } finally {
                runCatching { retriever.release() }
            }

            if (picture != null && picture.isNotEmpty()) {
                val buffer = Buffer().apply { write(picture) }
                return SourceResult(
                    source = ImageSource(buffer, context),
                    mimeType = null,
                    dataSource = DataSource.DISK
                )
            }
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            // Ignore extraction errors and return null
        }
        return null
    }

    class Factory(private val context: Context) : Fetcher.Factory<Uri> {
        override fun create(data: Uri, options: Options, imageLoader: ImageLoader): Fetcher? {
            val path = data.toString()
            if (path.startsWith("content://media/") && path.contains("/audio/media/")) {
                return AudioArtworkFetcher(data, context, options.size)
            }
            return null
        }
    }
}
