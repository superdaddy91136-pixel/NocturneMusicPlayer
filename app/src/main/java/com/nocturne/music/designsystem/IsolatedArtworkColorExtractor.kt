package com.nocturne.music.designsystem

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.util.LruCache
import androidx.compose.ui.graphics.Color
import androidx.core.graphics.ColorUtils
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.size.Size
import com.nocturne.music.model.Song
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class IsolatedArtworkColorExtractor @Inject constructor(
    @ApplicationContext private val context: Context
) {
    private val cache = LruCache<String, Color>(64)
    private val atmosphereCache = LruCache<String, ArtworkAtmosphere>(64)
    private val imageLoader by lazy { context.imageLoader }
    private val defaultColor = Color(0xFF141720) // CharcoalSurface (dark grey)

    suspend fun getArtworkColor(song: Song?): Color {
        return getArtworkTheme(song).first
    }

    suspend fun getArtworkTheme(song: Song?): Pair<Color, ArtworkAtmosphere> {
        if (song == null || song.albumArtUri.isNullOrBlank()) {
            return defaultColor to ArtworkAtmosphere()
        }

        val cacheKey = "${song.id}_${song.customArtworkUpdatedAtMs}"
        val cachedColor = cache.get(cacheKey)
        val cachedAtmosphere = atmosphereCache.get(cacheKey)
        if (cachedColor != null && cachedAtmosphere != null) {
            return cachedColor to cachedAtmosphere
        }

        return withContext(Dispatchers.IO) {
            try {
                val request = ImageRequest.Builder(context)
                    .data(song.albumArtUri)
                    .size(Size(128, 128))
                    .allowHardware(false)
                    .build()

                val result = imageLoader.execute(request)
                val bitmap = (result.drawable as? BitmapDrawable)?.bitmap

                if (bitmap != null && !bitmap.isRecycled) {
                    val palette = Palette.from(bitmap).maximumColorCount(16).generate()
                    val swatch = palette.dominantSwatch ?: palette.vibrantSwatch ?: palette.mutedSwatch
                    val accentSwatch = palette.lightVibrantSwatch
                        ?: palette.vibrantSwatch
                        ?: palette.lightMutedSwatch
                        ?: swatch
                    val secondarySwatch = palette.mutedSwatch ?: palette.darkVibrantSwatch ?: accentSwatch

                    val rawColorInt = swatch?.rgb ?: defaultColor.hashCode()
                    val tunedDarkColor = Color(ensureReadableDarkColor(rawColorInt))

                    val primaryAccent = accentSwatch?.rgb?.let { Color(ensureReadableAccentColor(it)) }
                        ?: Color.White
                    val secondaryGlow = secondarySwatch?.rgb?.let { Color(ensureReadableAccentColor(it)).copy(alpha = 0.72f) }
                        ?: primaryAccent.copy(alpha = 0.7f)

                    val atmosphere = ArtworkAtmosphere(
                        primaryAccent = primaryAccent,
                        secondaryGlow = secondaryGlow,
                        deepBackdrop = tunedDarkColor,
                        highlightPill = primaryAccent.copy(alpha = 0.22f)
                    )

                    cache.put(cacheKey, tunedDarkColor)
                    atmosphereCache.put(cacheKey, atmosphere)
                    tunedDarkColor to atmosphere
                } else {
                    defaultColor to ArtworkAtmosphere()
                }
            } catch (_: Exception) {
                defaultColor to ArtworkAtmosphere()
            }
        }
    }

    private fun ensureReadableDarkColor(colorInt: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(colorInt, hsl)
        hsl[1] = hsl[1].coerceAtMost(0.65f)
        hsl[2] = hsl[2].coerceIn(0.1f, 0.35f)
        return ColorUtils.HSLToColor(hsl)
    }

    private fun ensureReadableAccentColor(colorInt: Int): Int {
        val hsl = FloatArray(3)
        ColorUtils.colorToHSL(colorInt, hsl)
        hsl[1] = hsl[1].coerceIn(0.25f, 0.80f)
        hsl[2] = hsl[2].coerceIn(0.62f, 0.85f)
        return ColorUtils.HSLToColor(hsl)
    }

    fun clearCache() {
        cache.evictAll()
        atmosphereCache.evictAll()
    }
}
