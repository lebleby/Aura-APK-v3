package com.example.player

import android.app.NotificationManager
import android.content.ComponentName
import android.content.Context
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.DefaultMediaNotificationProvider
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.example.tile.AuraQuickSettingsTileService
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors

/**
 * AuraPlayerController, AuraPlaybackService (MediaSessionService), AuraWidgetProvider ve
 * AuraQuickSettingsTileService arasında aktif oynatıcı ve oturum senkronizasyonunu sağlayan merkezi köprü.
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
     * Harici denetimlerden (bildirim, kulaklık, widget, Quick Settings) oynat/duraklat çağrısını yürütür.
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

    /**
     * Şu anda ses oynatılıp oynatılmadığını döndürür.
     */
    fun isPlaying(): Boolean = controller?.nowPlayingState?.value?.isPlaying == true

    /**
     * Aktif bir parça yüklenmiş olup olmadığını döndürür.
     */
    fun hasActiveTrack(): Boolean = controller?.nowPlayingState?.value?.activeTrack != null

    /**
     * Varsa aktif parça adını döndürür.
     */
    fun activeTrackTitle(): String? = controller?.nowPlayingState?.value?.activeTrack?.title

    /**
     * Uyku zamanlayıcısı tamamlandığında oynatmayı duraklatır, medya bildirimini kaldırır ve Tile'ı günceller.
     */
    @OptIn(UnstableApi::class)
    fun pauseAndDismissNotification(context: Context) {
        controller?.pausePlayback()
        dismissMediaNotification(context)
    }

    /**
     * Medya servisinin ön plan bildirimini sonlandırır, bildirimleri temizler ve Tile'ı günceller.
     */
    @OptIn(UnstableApi::class)
    fun dismissMediaNotification(context: Context) {
        serviceInstance?.pauseAndDismissNotification()
        runCatching {
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            nm?.cancel(DefaultMediaNotificationProvider.DEFAULT_NOTIFICATION_ID)
            nm?.activeNotifications
                ?.filter { it.notification.channelId == DefaultMediaNotificationProvider.DEFAULT_CHANNEL_ID }
                ?.forEach { nm.cancel(it.id) }
        }
        AuraQuickSettingsTileService.requestTileUpdate(context)
    }
}
