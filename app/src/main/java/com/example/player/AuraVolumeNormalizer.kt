package com.example.player

import android.media.audiofx.LoudnessEnhancer
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Parçalar arası ses seviyesi farklarını dengelemek için Android LoudnessEnhancer efektini
 * aktif ExoPlayer audioSessionId üzerine bağlayan yönetici sınıfı.
 */
class AuraVolumeNormalizer {

    companion object {
        private const val TAG = "AuraVolumeNormalizer"
        const val DEFAULT_TARGET_GAIN_MB = 350
        private const val MIN_GAIN_MB = 150
        private const val MAX_GAIN_MB = 650
    }

    private val _isEnabled = MutableStateFlow(false)
    val isEnabled: StateFlow<Boolean> = _isEnabled.asStateFlow()

    private var loudnessEnhancer: LoudnessEnhancer? = null
    private var attachedSessionId: Int = 0
    private var currentTargetGainMb: Int = DEFAULT_TARGET_GAIN_MB

    /**
     * DataStore veya Ayarlar üzerinden ses seviyesi eşitleme özelliğini açar/kapatır.
     */
    fun setEnabled(enabled: Boolean) {
        _isEnabled.value = enabled
        applyToNative()
    }

    /**
     * Mevcut parça için varsa ölçülmüş RMS genliğine göre uyarlanabilir hedef kazanç belirler.
     */
    fun updateGainForTrackRms(rmsAmplitude: Double?) {
        currentTargetGainMb = if (rmsAmplitude != null && rmsAmplitude > 0.0) {
            // Hedef ~0.16 RMS etrafında dinamik kazanç dengelemesi
            val targetRms = 0.16
            val ratio = (targetRms / rmsAmplitude).coerceIn(0.6, 2.5)
            val gainDb = 20.0 * kotlin.math.log10(ratio)
            val computedMb = (gainDb * 100.0).toInt() + 250
            computedMb.coerceIn(MIN_GAIN_MB, MAX_GAIN_MB)
        } else {
            DEFAULT_TARGET_GAIN_MB
        }
        applyToNative()
    }

    /**
     * Aktif ExoPlayer oturum kimliğine LoudnessEnhancer bağlar.
     */
    fun attachToAudioSession(audioSessionId: Int) {
        if (audioSessionId <= 0) return
        if (attachedSessionId == audioSessionId && loudnessEnhancer != null) {
            applyToNative()
            return
        }

        releaseNative()
        attachedSessionId = audioSessionId

        runCatching {
            val enhancer = LoudnessEnhancer(audioSessionId)
            loudnessEnhancer = enhancer
            applyToNative()
            Log.i(TAG, "LoudnessEnhancer bağlandı: audioSessionId=$audioSessionId, enabled=${_isEnabled.value}")
        }.onFailure { err ->
            Log.w(TAG, "LoudnessEnhancer başlatılamadı: ${err.message}")
            releaseNative()
        }
    }

    /**
     * Mevcut etkinleştirme ve kazanç durumunu native LoudnessEnhancer nesnesine uygular.
     */
    private fun applyToNative() {
        val enhancer = loudnessEnhancer ?: return
        runCatching {
            val active = _isEnabled.value
            enhancer.setTargetGain(if (active) currentTargetGainMb else 0)
            enhancer.enabled = active
        }.onFailure { err ->
            Log.w(TAG, "LoudnessEnhancer uygulanamadı: ${err.message}")
        }
    }

    /**
     * Native LoudnessEnhancer kaynağını serbest bırakır.
     */
    fun release() {
        releaseNative()
        attachedSessionId = 0
    }

    private fun releaseNative() {
        runCatching { loudnessEnhancer?.release() }
        loudnessEnhancer = null
    }
}
