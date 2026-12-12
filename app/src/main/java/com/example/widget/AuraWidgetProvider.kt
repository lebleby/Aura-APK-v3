package com.example.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.example.MainActivity
import com.example.R
import com.example.player.AuraPlaybackBridge
import com.example.player.NowPlayingState

/**
 * Ana ekran widget'ı için mevcut parça başlığını, Oynat/Duraklat ve Sonraki kontrollerini sağlayan AppWidgetProvider.
 */
class AuraWidgetProvider : AppWidgetProvider() {

    companion object {
        const val ACTION_TOGGLE_PLAY_PAUSE = "com.example.widget.ACTION_TOGGLE_PLAY_PAUSE"
        const val ACTION_NEXT_TRACK = "com.example.widget.ACTION_NEXT_TRACK"
        private const val WIDGET_PREFS = "aura_widget_state"
        private const val KEY_TITLE = "widget_title"
        private const val KEY_ARTIST = "widget_artist"
        private const val KEY_IS_PLAYING = "widget_is_playing"

        /**
         * Oynatma durumu değiştikçe widget tercihlerini günceller ve tüm ana ekran widget'larını yeniler.
         */
        fun updateFromState(context: Context, state: NowPlayingState) {
            val prefs = context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
            val track = state.activeTrack
            prefs.edit()
                .putString(KEY_TITLE, track?.title.orEmpty())
                .putString(KEY_ARTIST, track?.channelName.orEmpty())
                .putBoolean(KEY_IS_PLAYING, state.isPlaying)
                .apply()

            refreshAllWidgets(context)
        }

        /**
         * Kayıtlı durumdan tüm Aura widget örneklerini yeniden çizer.
         */
        fun refreshAllWidgets(context: Context) {
            val manager = AppWidgetManager.getInstance(context) ?: return
            val component = ComponentName(context, AuraWidgetProvider::class.java)
            val widgetIds = manager.getAppWidgetIds(component)
            if (widgetIds.isEmpty()) return

            val prefs = context.getSharedPreferences(WIDGET_PREFS, Context.MODE_PRIVATE)
            val title = prefs.getString(KEY_TITLE, "").orEmpty()
                .ifBlank { context.getString(R.string.widget_no_track) }
            val artist = prefs.getString(KEY_ARTIST, "").orEmpty()
                .ifBlank { context.getString(R.string.app_name) }
            val isPlaying = prefs.getBoolean(KEY_IS_PLAYING, false)

            for (appWidgetId in widgetIds) {
                val views = buildRemoteViews(context, title, artist, isPlaying)
                manager.updateAppWidget(appWidgetId, views)
            }
        }

        /**
         * RemoteViews düzenini ve bekleyen tıklama Intent'lerini oluşturur.
         */
        private fun buildRemoteViews(
            context: Context,
            title: String,
            artist: String,
            isPlaying: Boolean
        ): RemoteViews {
            val views = RemoteViews(context.packageName, R.layout.aura_widget)
            views.setTextViewText(R.id.widget_track_title, title)
            views.setTextViewText(R.id.widget_track_artist, artist)
            views.setImageViewResource(
                R.id.widget_play_pause_button,
                if (isPlaying) R.drawable.ic_widget_pause else R.drawable.ic_widget_play
            )

            val launchIntent = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            val openAppPending = PendingIntent.getActivity(
                context,
                2001,
                launchIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_root, openAppPending)

            val playPauseIntent = Intent(context, AuraWidgetProvider::class.java).apply {
                action = ACTION_TOGGLE_PLAY_PAUSE
            }
            val playPausePending = PendingIntent.getBroadcast(
                context,
                2002,
                playPauseIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_play_pause_button, playPausePending)

            val nextIntent = Intent(context, AuraWidgetProvider::class.java).apply {
                action = ACTION_NEXT_TRACK
            }
            val nextPending = PendingIntent.getBroadcast(
                context,
                2003,
                nextIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_next_button, nextPending)

            return views
        }
    }

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray
    ) {
        refreshAllWidgets(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_TOGGLE_PLAY_PAUSE -> {
                if (!AuraPlaybackBridge.togglePlayPause()) {
                    openMainActivity(context)
                }
            }
            ACTION_NEXT_TRACK -> {
                if (!AuraPlaybackBridge.skipNext()) {
                    openMainActivity(context)
                }
            }
        }
    }

    private fun openMainActivity(context: Context) {
        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        runCatching { context.startActivity(launchIntent) }
    }
}
