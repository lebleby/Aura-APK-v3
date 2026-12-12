package com.example.player

import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors

/**
 * AuraPlayerController, AuraPlaybackService (MediaSessionService) ve AuraWidgetProvider arasında
 * aktif oynatıcı ve oturum senkronizasyonunu sağlayan merkezi köprü.
 */
object AuraPlaybackBridge {
    private const val TAG = "AuraPlaybackBridge"

    @Volatile
    var controller: AuraPlayerController? = null
        private set

    @Volatile
    private var serviceInstance: AuraPlaybackService? = null

    private var controllerFuture: ListenableFuture<MediaController>? = null

    /**
     * Aktif AuraPlayerController örneğini kaydeder ve varsa bağlı MediaSession'ı günceller.
     */
    fun attachController(auraController: AuraPlayerController) {
        controller = auraController
        serviceInstance?.syncActivePlayer(auraController.currentActivePlayer())
    }

    /**
     * Çalışan AuraPlaybackService örneğini köprüye bağlar.
     */
    fun attachService(service: AuraPlaybackService) {
        serviceInstance = service
        controller?.let { service.syncActivePlayer(it.currentActivePlayer()) }
    }

    /**
     * Servis durdurulduğunda referansı temizler.
     */
    fun detachService(service: AuraPlaybackService) {
        if (serviceInstance === service) {
            serviceInstance = null
        }
    }

    /**
     * Aktif ExoPlayer değiştiğinde MediaSession oynatıcısını günceller.
     */
    fun notifyActivePlayerChanged(player: Player) {
        serviceInstance?.syncActivePlayer(player)
    }

    /**
     * Oynatma başladığında MediaSessionService'i güvenli biçimde bağlar (bildirim + kilit ekranı denetimleri için).
     */
    fun ensureSessionConnected(context: Context) {
        if (serviceInstance != null || controllerFuture != null) return
        runCatching {
            val appCtx = context.applicationContext
            val token = SessionToken(appCtx, ComponentName(appCtx, AuraPlaybackService::class.java))
            val future = MediaController.Builder(appCtx, token).buildAsync()
            controllerFuture = future
            future.addListener(
                {
                    runCatching { future.get() }.onFailure { err ->
                        Log.w(TAG, "MediaController bağlantısı kurulamadı: ${err.message}")
                        controllerFuture = null
                    }
                },
                MoreExecutors.directExecutor()
            )
        }.onFailure { err ->
            Log.w(TAG, "SessionToken bağlama hatası: ${err.message}")
        }
    }

    /**
     * Harici denetimlerden (bildirim, kulaklık, widget) oynat/duraklat çağrısını yürütür.
     */
    fun togglePlayPause(): Boolean {
        val ctrl = controller ?: return false
        ctrl.toggleNowPlayingPlayPause()
        return true
    }

    /**
     * Harici denetimlerden sonraki parçaya geçer.
     */
    fun skipNext(): Boolean {
        val ctrl = controller ?: return false
        ctrl.skipToNext()
        return true
    }

    /**
     * Harici denetimlerden önceki parçaya geçer.
     */
    fun skipPrevious(): Boolean {
        val ctrl = controller ?: return false
        ctrl.skipToPrevious()
        return true
    }
}
