package com.nocturne.music.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.widget.RemoteViews
import com.nocturne.music.MainActivity
import com.nocturne.music.R
import com.nocturne.music.playback.PlaybackService

class NocturnePlaybackWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        for (appWidgetId in appWidgetIds) {
            val prefs = context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
            val title = prefs.getString(KEY_TITLE, context.getString(R.string.app_name))
            val artist = prefs.getString(KEY_ARTIST, "Tap to browse music")
            val isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false)
            val views = buildRemoteViews(
                context = context,
                title = title,
                artist = artist,
                isPlaying = isPlaying,
                artworkBitmap = null
            )
            appWidgetManager.updateAppWidget(appWidgetId, views)
        }
    }

    companion object {
        const val ACTION_WIDGET_PLAY_PAUSE = "com.nocturne.music.widget.ACTION_PLAY_PAUSE"
        const val ACTION_WIDGET_NEXT = "com.nocturne.music.widget.ACTION_NEXT"
        const val ACTION_WIDGET_PREV = "com.nocturne.music.widget.ACTION_PREV"

        private const val WIDGET_PREFS = "nocturne_widget_state"
        private const val KEY_TITLE = "title"
        private const val KEY_ARTIST = "artist"
        private const val KEY_IS_PLAYING = "is_playing"

        fun updateAllWidgets(
            context: Context,
            title: String?,
            artist: String?,
            isPlaying: Boolean,
            artworkBitmap: Bitmap?
        ) {
            val safeTitle = title?.takeIf { it.isNotBlank() } ?: context.getString(R.string.app_name)
            val safeArtist = artist?.takeIf { it.isNotBlank() } ?: "Nocturne Offline Player"

            context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
                .edit()
                .putString(KEY_TITLE, safeTitle)
                .putString(KEY_ARTIST, safeArtist)
                .putBoolean(KEY_IS_PLAYING, isPlaying)
                .apply()

            val manager = AppWidgetManager.getInstance(context)
            val component = ComponentName(context, NocturnePlaybackWidgetProvider::class.java)
            val appWidgetIds = manager.getAppWidgetIds(component)
            if (appWidgetIds.isEmpty()) return

            val views = buildRemoteViews(
                context = context,
                title = safeTitle,
                artist = safeArtist,
                isPlaying = isPlaying,
                artworkBitmap = artworkBitmap
            )
            for (widgetId in appWidgetIds) {
                manager.updateAppWidget(widgetId, views)
            }
        }

        private fun buildRemoteViews(
            context: Context,
            title: String?,
            artist: String?,
            isPlaying: Boolean,
            artworkBitmap: Bitmap?
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.widget_playback)
            views.setTextViewText(R.id.widget_title, title ?: context.getString(R.string.app_name))
            views.setTextViewText(R.id.widget_artist, artist ?: "Tap to browse music")
            views.setImageViewResource(
                R.id.widget_btn_play_pause,
                if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
            )
            if (artworkBitmap != null && !artworkBitmap.isRecycled) {
                views.setImageViewBitmap(R.id.widget_artwork, artworkBitmap)
            } else {
                views.setImageViewResource(R.id.widget_artwork, R.drawable.ic_music_note)
            }

            val openAppIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPendingIntent = PendingIntent.getActivity(
                context,
                100,
                openAppIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_artwork, openAppPendingIntent)
            views.setOnClickPendingIntent(R.id.widget_track_info, openAppPendingIntent)

            views.setOnClickPendingIntent(
                R.id.widget_btn_prev,
                buildServiceActionPendingIntent(context, 101, ACTION_WIDGET_PREV)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_play_pause,
                buildServiceActionPendingIntent(context, 102, ACTION_WIDGET_PLAY_PAUSE)
            )
            views.setOnClickPendingIntent(
                R.id.widget_btn_next,
                buildServiceActionPendingIntent(context, 103, ACTION_WIDGET_NEXT)
            )
            return views
        }

        private fun buildServiceActionPendingIntent(
            context: Context,
            requestCode: Int,
            action: String
        ): PendingIntent {
            val intent = Intent(context, PlaybackService::class.java).apply {
                this.action = action
            }
            return PendingIntent.getForegroundService(
                context,
                requestCode,
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }
    }
}
