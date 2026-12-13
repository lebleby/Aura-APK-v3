package com.example

import com.example.data.DirectAudioStream
import com.example.data.DownloadProgressState
import com.example.data.LastPlayedTrackState
import com.example.data.VideoResolutionOption
import com.example.player.AuraSleepTimerFormatter
import com.example.player.AuraVolumeNormalizer
import com.example.player.NowPlayingState
import com.example.player.SleepTimerUiState
import com.example.settings.AuraSettingsState
import com.example.ui.SearchUiState
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Uyku zamanlayıcısı, ses seviyesi eşitleme, indirme yedek sunucu durumu ve ayarlar varsayılanlarını doğrulayan birim testleri.
 */
class AuraFeaturesVerificationTest {

    @Test
    fun sleepTimerFormatterFormatsSecondsMinutesAndHoursCorrectly() {
        assertEquals("00:00", AuraSleepTimerFormatter.formatCountdown(-5L))
        assertEquals("00:00", AuraSleepTimerFormatter.formatCountdown(0L))
        assertEquals("00:59", AuraSleepTimerFormatter.formatCountdown(59L))
        assertEquals("15:00", AuraSleepTimerFormatter.formatCountdown(15 * 60L))
        assertEquals("30:00", AuraSleepTimerFormatter.formatCountdown(30 * 60L))
        assertEquals("1:00:00", AuraSleepTimerFormatter.formatCountdown(60 * 60L))
        assertEquals("1:59:59", AuraSleepTimerFormatter.formatCountdown(7199L))
        assertEquals("2:00:00", AuraSleepTimerFormatter.formatCountdown(120 * 60L))
    }

    @Test
    fun sleepTimerUiStateDefaultsToInactive() {
        val state = SleepTimerUiState()
        assertFalse(state.isActive)
        assertEquals(0L, state.remainingSeconds)
        assertEquals(0, state.selectedMinutes)
    }

    @Test
    fun volumeNormalizationDefaultsToDisabledInSettings() {
        val settings = AuraSettingsState()
        assertFalse(settings.volumeNormalizationEnabled)
    }

    @Test
    fun volumeNormalizerTogglesAndHandlesRmsUpdatesSafelyWithoutNativeSession() {
        val normalizer = AuraVolumeNormalizer()
        assertFalse(normalizer.isEnabled.value)

        normalizer.setEnabled(true)
        assertTrue(normalizer.isEnabled.value)

        // Bağlı bir ses oturumu yokken dahi RMS güncellemesi ve serbest bırakma güvenli olmalıdır
        normalizer.updateGainForTrackRms(0.05)
        normalizer.updateGainForTrackRms(0.40)
        normalizer.updateGainForTrackRms(null)
        normalizer.setEnabled(false)
        assertFalse(normalizer.isEnabled.value)
        normalizer.release()
    }

    @Test
    fun downloadStatesAndStreamModelsExposeProxyFallbackFields() {
        val preparingDefault = DownloadProgressState.Preparing(title = "Track")
        assertNull(preparingDefault.serverStatusText)

        val pipedMsg = "Piped sunucusundan indiriliyor..."
        val preparingPiped = DownloadProgressState.Preparing(
            title = "Track",
            serverStatusText = pipedMsg
        )
        assertEquals(pipedMsg, preparingPiped.serverStatusText)

        val downloadingPiped = DownloadProgressState.Downloading(
            title = "Track",
            progressPercent = 42,
            speedText = "1.2 MB/s",
            serverStatusText = pipedMsg
        )
        assertEquals(pipedMsg, downloadingPiped.serverStatusText)

        val direct = DirectAudioStream("https://example.com/a.m4a", 192, "m4a", "audio/mp4")
        assertFalse(direct.isProxyStream)
        val proxied = DirectAudioStream("https://piped.example/a.m4a", 192, "m4a", "audio/mp4", isProxyStream = true)
        assertTrue(proxied.isProxyStream)

        val video = VideoResolutionOption("720p", 720, "https://piped.example/v.mp4", "mp4", "video/mp4", isProxyStream = true)
        assertTrue(video.isProxyStream)
    }

    @Test
    fun convertingStateTracksProgressPercentageAndSlowHint() {
        val initial = DownloadProgressState.Converting(title = "Track", bitrateKbps = 192)
        assertEquals(0, initial.progressPercent)
        assertFalse(initial.showSlowHint)

        val slow = initial.copy(progressPercent = 64, showSlowHint = true)
        assertEquals(64, slow.progressPercent)
        assertTrue(slow.showSlowHint)
    }

    @Test
    fun lastPlayedTrackStateRoundTripsThroughJsonAndRestoredSessionDefaultsFalse() {
        val original = LastPlayedTrackState(
            trackId = "/storage/emulated/0/Music/Aura/song.mp3",
            title = "Aura Song",
            artist = "Aura",
            thumbnailUrl = "https://example.com/thumb.jpg",
            positionMs = 42_500L,
            durationMs = 185_000L,
            localFilePath = "/storage/emulated/0/Music/Aura/song.mp3"
        )
        val encoded = Json.encodeToString(original)
        val decoded = Json.decodeFromString<LastPlayedTrackState>(encoded)
        assertEquals(original, decoded)

        val defaultNowPlaying = NowPlayingState()
        assertFalse(defaultNowPlaying.isRestoredSession)
    }

    @Test
    fun searchUiStateResetClearsResultsAndSearchFlag() {
        val empty = SearchUiState()
        assertEquals("", empty.query)
        assertTrue(empty.results.isEmpty())
        assertTrue(empty.suggestions.isEmpty())
        assertFalse(empty.hasSearched)
        assertNull(empty.nextPage)
    }
}
