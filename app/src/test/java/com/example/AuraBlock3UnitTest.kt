package com.example

import androidx.compose.ui.graphics.Color
import com.example.data.AuraTextSearch
import com.example.data.AuraThemeType
import com.example.data.AuraTrackRef
import com.example.data.DownloadedMediaItem
import com.example.data.LibrarySortOption
import com.example.data.LibrarySorter
import com.example.data.MediaType
import com.example.data.SearchHistoryHelper
import com.example.player.EqualizerPreset
import com.example.player.EqualizerPresetLogic
import com.example.player.HeadphoneClickDetector
import com.example.ui.theme.AuraAllPalettes
import com.example.ui.theme.LuxuryGoldPalette
import com.example.ui.theme.paletteForTheme
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Blok 3 özellikleri için saf JVM birim testleri:
 * Arama geçmişi, Türkçe uyumlu kütüphane arama/sıralama, ekolayzır ön ayarları ve kulaklık tıklama algılayıcı.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AuraBlock3UnitTest {

    @Test
    fun searchHistory_addsNewestFirst_deduplicates_andCapsAt20() {
        var history = emptyList<String>()
        for (i in 1..25) {
            history = SearchHistoryHelper.addQuery(history, "Song $i")
        }

        assertEquals(SearchHistoryHelper.MAX_HISTORY_SIZE, history.size)
        assertEquals("Song 25", history.first())
        assertEquals("Song 6", history.last())

        // Büyük/küçük harf duyarsız yinelenen sorguyu en başa taşır
        history = SearchHistoryHelper.addQuery(history, "  song 10  ")
        assertEquals(SearchHistoryHelper.MAX_HISTORY_SIZE, history.size)
        assertEquals("song 10", history.first())

        val afterRemove = SearchHistoryHelper.removeQuery(history, "song 10")
        assertFalse(afterRemove.contains("song 10"))
    }

    @Test
    fun turkishTextNormalization_matchesAndFiltersLocally() {
        assertEquals("sarki", AuraTextSearch.normalizeForSearch("Şarkı"))
        assertEquals("istanbul ciglik gunes ozlem", AuraTextSearch.normalizeForSearch("İSTANBUL ÇIĞLIK GÜNEŞ ÖZLEM"))

        assertTrue(AuraTextSearch.matches("Sezen Aksu - Gülümse", "gulumse"))
        assertTrue(AuraTextSearch.matches("Barış Manço - Dağlar Dağlar", "baris daglar"))
        assertFalse(AuraTextSearch.matches("Tarkan - Kuzu Kuzu", "rock"))

        val localFiltered = SearchHistoryHelper.filterSuggestions(
            history = listOf("Şebnem Ferah", "Tarkan", "İstanbul Hatırası"),
            query = "sebnem"
        )
        assertEquals(listOf("Şebnem Ferah"), localFiltered)
    }

    @Test
    fun librarySorter_filtersAndSortsDownloadedItemsInAll6Modes() {
        val items = listOf(
            DownloadedMediaItem(
                id = "1",
                displayName = "Zeynep.mp3",
                filePath = "/music/Zeynep.mp3",
                sizeBytes = 1000L,
                durationMs = 180_000L,
                mediaType = MediaType.AUDIO,
                mimeType = "audio/mpeg",
                contentUri = null,
                fileUri = null,
                lastModifiedMs = 100L
            ),
            DownloadedMediaItem(
                id = "2",
                displayName = "Açelya.mp3",
                filePath = "/music/Acelya.mp3",
                sizeBytes = 2000L,
                durationMs = 90_000L,
                mediaType = MediaType.AUDIO,
                mimeType = "audio/mpeg",
                contentUri = null,
                fileUri = null,
                lastModifiedMs = 300L
            ),
            DownloadedMediaItem(
                id = "3",
                displayName = "Bora.mp3",
                filePath = "/music/Bora.mp3",
                sizeBytes = 3000L,
                durationMs = 240_000L,
                mediaType = MediaType.AUDIO,
                mimeType = "audio/mpeg",
                contentUri = null,
                fileUri = null,
                lastModifiedMs = 200L
            )
        )

        assertEquals(
            listOf("Açelya.mp3", "Bora.mp3", "Zeynep.mp3"),
            LibrarySorter.filterAndSortItems(items, "", LibrarySortOption.NAME_ASC).map { it.displayName }
        )
        assertEquals(
            listOf("Zeynep.mp3", "Bora.mp3", "Açelya.mp3"),
            LibrarySorter.filterAndSortItems(items, "", LibrarySortOption.NAME_DESC).map { it.displayName }
        )
        assertEquals(
            listOf("Açelya.mp3", "Bora.mp3", "Zeynep.mp3"),
            LibrarySorter.filterAndSortItems(items, "", LibrarySortOption.DATE_NEWEST).map { it.displayName }
        )
        assertEquals(
            listOf("Zeynep.mp3", "Bora.mp3", "Açelya.mp3"),
            LibrarySorter.filterAndSortItems(items, "", LibrarySortOption.DATE_OLDEST).map { it.displayName }
        )
        assertEquals(
            listOf("Açelya.mp3", "Zeynep.mp3", "Bora.mp3"),
            LibrarySorter.filterAndSortItems(items, "", LibrarySortOption.DURATION_SHORT).map { it.displayName }
        )
        assertEquals(
            listOf("Bora.mp3", "Zeynep.mp3", "Açelya.mp3"),
            LibrarySorter.filterAndSortItems(items, "", LibrarySortOption.DURATION_LONG).map { it.displayName }
        )
        assertEquals(
            listOf("Açelya.mp3"),
            LibrarySorter.filterAndSortItems(items, "acel", LibrarySortOption.NAME_ASC).map { it.displayName }
        )
    }

    @Test
    fun librarySorter_filtersAndSortsFavorites() {
        val favorites = listOf(
            AuraTrackRef(key = "1", title = "Çilek", channelName = "Sanatçı B", durationMs = 200_000L),
            AuraTrackRef(key = "2", title = "Anka", channelName = "Sanatçı A", durationMs = 100_000L)
        )

        assertEquals(
            listOf("Anka", "Çilek"),
            LibrarySorter.filterAndSortFavorites(favorites, "", LibrarySortOption.NAME_ASC).map { it.title }
        )
        assertEquals(
            listOf("Çilek"),
            LibrarySorter.filterAndSortFavorites(favorites, "cilek", LibrarySortOption.DATE_NEWEST).map { it.title }
        )
        assertEquals(
            listOf("Anka", "Çilek"),
            LibrarySorter.filterAndSortFavorites(favorites, "", LibrarySortOption.DURATION_SHORT).map { it.title }
        )
    }

    @Test
    fun equalizerPresetLogic_returnsClampedBandsAndFormatsFrequencies() {
        val bass = EqualizerPresetLogic.levelsForPreset(EqualizerPreset.BASS_BOOST.index, minMb = -500, maxMb = 500)
        assertEquals(5, bass.size)
        assertEquals(500, bass[0])
        assertTrue(bass.all { it in -500..500 })

        assertEquals("60Hz", EqualizerPresetLogic.formatCenterFreqHz(60_000))
        assertEquals("3.6kHz", EqualizerPresetLogic.formatCenterFreqHz(3_600_000))
        assertEquals("14kHz", EqualizerPresetLogic.formatCenterFreqHz(14_000_000))
    }

    @Test
    fun headphoneClickDetector_distinguishesSingleDoubleAndTripleClicks() = runTest {
        var singles = 0
        var doubles = 0
        var triples = 0

        val detector = HeadphoneClickDetector(
            scope = this,
            multiClickWindowMs = 500L,
            onSingleClick = { singles += 1 },
            onDoubleClick = { doubles += 1 },
            onTripleClick = { triples += 1 }
        )

        // Tek tıklama -> Oynat/Duraklat
        detector.registerClick()
        advanceTimeBy(550L)
        runCurrent()
        assertEquals(1, singles)
        assertEquals(0, doubles)
        assertEquals(0, triples)

        // Çift tıklama -> Sonraki şarkı
        detector.registerClick()
        advanceTimeBy(150L)
        detector.registerClick()
        advanceTimeBy(550L)
        runCurrent()
        assertEquals(1, singles)
        assertEquals(1, doubles)
        assertEquals(0, triples)

        // Üçlü tıklama -> Önceki şarkı
        detector.registerClick()
        advanceTimeBy(120L)
        detector.registerClick()
        advanceTimeBy(120L)
        detector.registerClick()
        runCurrent()
        assertEquals(1, singles)
        assertEquals(1, doubles)
        assertEquals(1, triples)
    }

    @Test
    fun luxuryGoldTheme_isRegisteredAs7thThemeWithExactColors() {
        assertEquals(7, AuraThemeType.entries.size)
        assertEquals(7, AuraAllPalettes.size)
        assertEquals(LuxuryGoldPalette, paletteForTheme(AuraThemeType.LUXURY_GOLD))

        assertEquals(Color(0xFF0A0806), LuxuryGoldPalette.background)
        assertEquals(Color(0xFF1A1410), LuxuryGoldPalette.surface)
        assertEquals(Color(0xFFD4A857), LuxuryGoldPalette.accentPrimary)
        assertEquals(Color(0xFFF0C674), LuxuryGoldPalette.accentSecondary)
        assertEquals(Color(0xFFF5F0E8), LuxuryGoldPalette.text)
        assertEquals(Color(0xFFA89880), LuxuryGoldPalette.textMuted)
        assertEquals(Color(0xFFE8B84B), LuxuryGoldPalette.favoriteHeartColor)
    }

    @Test
    fun youTubeVideoIdExtraction_extractsFromVariousUrlFormats() {
        assertEquals("dQw4w9WgXcQ", com.example.data.YouTubeRepository.extractYouTubeVideoId("https://www.youtube.com/watch?v=dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", com.example.data.YouTubeRepository.extractYouTubeVideoId("https://youtu.be/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", com.example.data.YouTubeRepository.extractYouTubeVideoId("https://www.youtube.com/shorts/dQw4w9WgXcQ"))
        assertEquals("dQw4w9WgXcQ", com.example.data.YouTubeRepository.extractYouTubeVideoId("https://www.youtube.com/embed/dQw4w9WgXcQ"))
    }

    @Test
    fun streamCache_storesAndRetrievesAudioAndVideoStreams() {
        val testUrl = "https://www.youtube.com/watch?v=cacheTest123"
        val testStream = com.example.data.DirectAudioStream(
            url = "https://rr1---sn-test.googlevideo.com/videoplayback?id=123",
            averageBitrateKbps = 192,
            fileExtension = "m4a",
            mimeType = "audio/mp4"
        )

        com.example.data.YouTubeRepository.cacheAudioStream(testUrl, testStream)
        val cached = com.example.data.YouTubeRepository.getCachedAudioStream(testUrl)
        assertEquals(testStream.url, cached?.url)
        assertEquals(192, cached?.averageBitrateKbps)
    }

    @Test
    fun downloadProgressState_supportsSpeedText() {
        val downloading = com.example.data.DownloadProgressState.Downloading(
            title = "Test Song",
            progressPercent = 45,
            speedText = "2.4 MB/s"
        )
        assertEquals("2.4 MB/s", downloading.speedText)
        assertEquals(45, downloading.progressPercent)
    }
}
