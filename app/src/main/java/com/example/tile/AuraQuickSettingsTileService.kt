package com.example.tile

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.util.Log
import com.example.MainActivity
import com.example.R
import com.example.player.AuraPlaybackBridge

/**
 * Android Hızlı Ayarlar (Quick Settings) panelinde "Aura" düğmesini sağlayan TileService.
 * Tek dokunuş oynat/duraklat geçişi yapar; uzun basma ise Android QS_TILE_PREFERENCES ile uygulamayı açar.
 */
class AuraQuickSettingsTileService : TileService() {

    companion object {
        private const val TAG = "AuraQsTileService"

        /**
         * Oynatma durumu değiştiğinde sistem Hızlı Ayarlar karesinin yeniden dinlenmesini ister.
         */
        fun requestTileUpdate(context: Context) {
            runCatching {
                requestListeningState(
                    context.applicationContext,
                    ComponentName(context.applicationContext, AuraQuickSettingsTileService::class.java)
                )
            }
        }
    }

    override fun onStartListening() {
        super.onStartListening()
        syncTileUi()
    }

    override fun onClick() {
        super.onClick()
        val hasActiveSession = AuraPlaybackBridge.hasActiveTrack()
        if (hasActiveSession && AuraPlaybackBridge.togglePlayPause()) {
            syncTileUi()
        } else {
            // Aktif parça yoksa veya oynatıcı henüz başlatılmadıysa uygulamayı aç
            openAppFromTile()
        }
    }

    private fun syncTileUi() {
        val tile = qsTile ?: return
        val isPlaying = AuraPlaybackBridge.isPlaying()
        val activeTitle = AuraPlaybackBridge.activeTrackTitle()

        tile.label = getString(R.string.app_name)
        tile.state = if (isPlaying) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when {
                !activeTitle.isNullOrBlank() -> activeTitle
                isPlaying -> getString(R.string.qs_tile_playing)
                else -> getString(R.string.qs_tile_paused)
            }
        }
        runCatching { tile.updateTile() }
            .onFailure { err -> Log.w(TAG, "Tile güncelleme hatası: ${err.message}") }
    }

    private fun openAppFromTile() {
        val launchIntent = Intent(this, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pendingIntent = PendingIntent.getActivity(
                    this,
                    3001,
                    launchIntent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                startActivityAndCollapse(pendingIntent)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(launchIntent)
            }
        }.onFailure { err ->
            Log.w(TAG, "Tile'dan uygulama açılamadı: ${err.message}")
        }
    }
}
