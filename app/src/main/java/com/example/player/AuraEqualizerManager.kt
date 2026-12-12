package com.example.player

import android.media.audiofx.Equalizer
import android.util.Log
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/**
 * 5 bantlı ekolayzır ön ayarlarını tanımlar.
 */
enum class EqualizerPreset(val index: Int) {
    NORMAL(0),
    BASS_BOOST(1),
    VOCAL(2),
    ROCK(3),
    POP(4),
    JAZZ(5)
}

/**
 * Ekolayzır UI durumunu temsil eder (60Hz, 230Hz, 910Hz, 3.6kHz, 14kHz bantları).
 */
data class EqualizerUiState(
    val enabled: Boolean = false,
    val selectedPresetIndex: Int = 0,
    val bandLevelsMb: List<Int> = listOf(0, 0, 0, 0, 0),
    val bandLabelsHz: List<String> = DEFAULT_BAND_LABELS,
    val minLevelMb: Int = -1500,
    val maxLevelMb: Int = 1500,
    val isHardwareSupported: Boolean = true
) {
    companion object {
        val DEFAULT_BAND_LABELS = listOf("60Hz", "230Hz", "910Hz", "3.6kHz", "14kHz")
    }
}

/**
 * Ön ayar bant eğrilerini ve seviye sıkıştırmayı sağlayan saf yardımcı nesne.
 */
object EqualizerPresetLogic {
    private val presetCurvesMb = mapOf(
        EqualizerPreset.NORMAL.index to listOf(0, 0, 0, 0, 0),
        EqualizerPreset.BASS_BOOST.index to listOf(650, 420, 80, -60, 120),
        EqualizerPreset.VOCAL.index to listOf(-250, 120, 520, 450, 180),
        EqualizerPreset.ROCK.index to listOf(480, 220, -140, 320, 520),
        EqualizerPreset.POP.index to listOf(-120, 260, 420, 280, -100),
        EqualizerPreset.JAZZ.index to listOf(350, 200, -180, 260, 420)
    )

    /**
     * Seçilen ön ayar indeksine karşılık gelen 5 bantlı mB seviyesini sınırlandırılmış olarak döner.
     */
    fun levelsForPreset(presetIndex: Int, minMb: Int = -1500, maxMb: Int = 1500): List<Int> {
        val raw = presetCurvesMb[presetIndex] ?: listOf(0, 0, 0, 0, 0)
        return raw.map { it.coerceIn(minMb, maxMb) }
    }

    /**
     * Verilen frekans etiketini okunabilir biçimde formatlar (örn. 60Hz, 3.6kHz).
     */
    fun formatCenterFreqHz(milliHz: Int): String {
        val hz = milliHz / 1000.0
        return if (hz >= 1000.0) {
            val khz = (hz / 100.0).roundToInt() / 10.0
            if (khz % 1.0 == 0.0) "${khz.toInt()}kHz" else "${khz}kHz"
        } else {
            "${hz.roundToInt()}Hz"
        }
    }
}

/**
 * Android android.media.audiofx.Equalizer motorunu aktif ExoPlayer audioSessionId üzerine bağlar.
 */
class AuraEqualizerManager {
    companion object {
        private const val TAG = "AuraEqualizerManager"
    }

    private val _state = MutableStateFlow(EqualizerUiState())
    val state: StateFlow<EqualizerUiState> = _state.asStateFlow()

    private var nativeEqualizer: Equalizer? = null
    private var attachedSessionId: Int = 0

    /**
     * DataStore'dan yüklenen başlangıç ekolayzır tercihlerini belleğe uygular.
     */
    fun syncFromPreferences(enabled: Boolean, presetIndex: Int, bandLevelsMb: List<Int>) {
        val normalized = if (bandLevelsMb.size == 5) bandLevelsMb else listOf(0, 0, 0, 0, 0)
        _state.value = _state.value.copy(
            enabled = enabled,
            selectedPresetIndex = presetIndex,
            bandLevelsMb = normalized.map {
                it.coerceIn(_state.value.minLevelMb, _state.value.maxLevelMb)
            }
        )
        applyToNativeEqualizer()
    }

    /**
     * Aktif ExoPlayer oturum kimliğine donanım/yazılım ekolayzırını bağlar.
     */
    fun attachToAudioSession(audioSessionId: Int) {
        if (audioSessionId <= 0) return
        if (attachedSessionId == audioSessionId && nativeEqualizer != null) {
            applyToNativeEqualizer()
            return
        }

        releaseNative()
        attachedSessionId = audioSessionId

        runCatching {
            val eq = Equalizer(0, audioSessionId)
            val range = eq.bandLevelRange
            val minMb = range.getOrNull(0)?.toInt() ?: -1500
            val maxMb = range.getOrNull(1)?.toInt() ?: 1500
            val bandsCount = eq.numberOfBands.toInt().coerceAtLeast(1)
            val labels = (0 until 5).map { idx ->
                if (idx < bandsCount) {
                    EqualizerPresetLogic.formatCenterFreqHz(eq.getCenterFreq(idx.toShort()))
                } else {
                    EqualizerUiState.DEFAULT_BAND_LABELS[idx]
                }
            }
            nativeEqualizer = eq
            _state.value = _state.value.copy(
                bandLabelsHz = labels,
                minLevelMb = minMb,
                maxLevelMb = maxMb,
                isHardwareSupported = true,
                bandLevelsMb = _state.value.bandLevelsMb.map { it.coerceIn(minMb, maxMb) }
            )
            applyToNativeEqualizer()
            Log.i(TAG, "Equalizer bağlandı: audioSessionId=$audioSessionId, bands=$bandsCount, range=[$minMb..$maxMb]")
        }.onFailure { err ->
            Log.w(TAG, "Cihazda AudioEffect Equalizer başlatılamadı (emülatör/kısıtlı oturum): ${err.message}")
            _state.value = _state.value.copy(isHardwareSupported = false)
            releaseNative()
        }
    }

    /**
     * Ekolayzırı açar veya kapatır.
     */
    fun setEnabled(enabled: Boolean): EqualizerUiState {
        _state.value = _state.value.copy(enabled = enabled)
        applyToNativeEqualizer()
        return _state.value
    }

    /**
     * Hazır ekolayzır ön ayarını (Normal, Bass Boost, Vocal, Rock, Pop, Jazz) uygular.
     */
    fun applyPreset(preset: EqualizerPreset): EqualizerUiState {
        val current = _state.value
        val levels = EqualizerPresetLogic.levelsForPreset(
            presetIndex = preset.index,
            minMb = current.minLevelMb,
            maxMb = current.maxLevelMb
        )
        _state.value = current.copy(
            enabled = true,
            selectedPresetIndex = preset.index,
            bandLevelsMb = levels
        )
        applyToNativeEqualizer()
        return _state.value
    }

    /**
     * Tek bir frekans bandının mB kazancını günceller (kullanıcı özelleştirmesi).
     */
    fun setBandLevel(bandIndex: Int, levelMb: Int): EqualizerUiState {
        if (bandIndex !in 0..4) return _state.value
        val current = _state.value
        val clamped = levelMb.coerceIn(current.minLevelMb, current.maxLevelMb)
        val updated = current.bandLevelsMb.toMutableList().apply {
            this[bandIndex] = clamped
        }
        _state.value = current.copy(
            enabled = true,
            selectedPresetIndex = -1,
            bandLevelsMb = updated
        )
        applyToNativeEqualizer()
        return _state.value
    }

    /**
     * Mevcut durumu native Equalizer nesnesine güvenli biçimde yazar.
     */
    private fun applyToNativeEqualizer() {
        val eq = nativeEqualizer ?: return
        val current = _state.value
        runCatching {
            eq.enabled = current.enabled
            val count = eq.numberOfBands.toInt().coerceAtMost(current.bandLevelsMb.size)
            for (i in 0 until count) {
                val targetLevel = current.bandLevelsMb[i]
                    .coerceIn(current.minLevelMb, current.maxLevelMb)
                    .toShort()
                eq.setBandLevel(i.toShort(), targetLevel)
            }
        }.onFailure { err ->
            Log.w(TAG, "Equalizer band ayarı uygulanamadı: ${err.message}")
        }
    }

    /**
     * Native Equalizer kaynağını temizler.
     */
    fun release() {
        releaseNative()
        attachedSessionId = 0
    }

    private fun releaseNative() {
        runCatching { nativeEqualizer?.release() }
        nativeEqualizer = null
    }
}
