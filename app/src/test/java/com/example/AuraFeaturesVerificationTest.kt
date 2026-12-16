package com.example

import com.example.data.DirectAudioStream
import com.example.data.DownloadProgressState
import com.example.data.DownloadTaskItem
import com.example.data.HomeFeedResult
import com.example.data.LastPlayedTrackState
import com.example.data.Mp3Quality
import com.example.data.VideoResolutionOption
import com.example.data.YouTubeTrackResult
import com.example.data.toTrackRef
import com.example.player.AuraSleepTimerFormatter
import com.example.player.AuraVolumeNormalizer
import com.example.player.NowPlayingState
import com.example.player.SleepTimerUiState
import com.example.settings.AuraSettingsState
import com.example.ui.ActionSheetsUiState
import com.example.ui.HomeFeedUiState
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
    fun convertingStateTracksProgressPercentageSlowHintAndEstimatedRemainingTime() {
        val initial = DownloadProgressState.Converting(title = "Track", bitrateKbps = 192)
        assertEquals(0, initial.progressPercent)
        assertFalse(initial.showSlowHint)
        assertNull(initial.estimatedRemainingText)

        val withEta = initial.copy(
            progressPercent = 25,
            showSlowHint = true,
            estimatedRemainingText = "~15 saniye kaldı"
        )
        assertEquals(25, withEta.progressPercent)
        assertTrue(withEta.showSlowHint)
        assertEquals("~15 saniye kaldı", withEta.estimatedRemainingText)

        // İlk %3 ve ilk 500ms içinde gürültülü tahmin üretilmez
        assertNull(com.example.data.MediaDownloadManager.estimateRemainingSeconds(200L, 1))
        assertNull(com.example.data.MediaDownloadManager.estimateRemainingSeconds(600L, 2))
        assertNull(com.example.data.MediaDownloadManager.estimateRemainingSeconds(300L, 10))
        // %25'te 5 saniye geçmişse kalan süre ~15 saniye olmalıdır
        assertEquals(15, com.example.data.MediaDownloadManager.estimateRemainingSeconds(5_000L, 25))
        // %100'de kalan süre null döner
        assertNull(com.example.data.MediaDownloadManager.estimateRemainingSeconds(20_000L, 100))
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

    @Test
    fun multiDownloadTaskItemAndSheetsStateSupportConcurrentDownloads() {
        val track = YouTubeTrackResult(
            id = "1",
            title = "Song One",
            channelName = "Artist",
            durationSeconds = 210L,
            thumbnailUrl = "https://example.com/1.jpg",
            videoWatchUrl = "https://www.youtube.com/watch?v=1"
        )
        val task = DownloadTaskItem(
            taskId = "task_1",
            track = track,
            mediaLabel = "192 kbps MP3",
            state = DownloadProgressState.Downloading(title = "Song One", progressPercent = 55),
            isAudio = true,
            mp3Quality = Mp3Quality.Q192
        )
        assertEquals("task_1", task.taskId)
        assertEquals("192 kbps MP3", task.mediaLabel)
        assertTrue(task.isAudio)

        val sheets = ActionSheetsUiState()
        assertFalse(sheets.showActiveDownloadsSheet)
        assertTrue(sheets.copy(showActiveDownloadsSheet = true).showActiveDownloadsSheet)
    }

    @Test
    fun homeFeedModelsHoldAllThreeYouTubeMusicStyleSections() {
        val track = YouTubeTrackResult(
            id = "abc",
            title = "Quick Pick",
            channelName = "Channel",
            durationSeconds = 180L,
            thumbnailUrl = "https://example.com/thumb.jpg",
            videoWatchUrl = "https://www.youtube.com/watch?v=abc"
        )
        val result = HomeFeedResult(
            quickPicks = listOf(track),
            forYou = listOf(track),
            newReleases = listOf(track)
        )
        assertEquals(1, result.quickPicks.size)
        assertEquals(1, result.forYou.size)
        assertEquals(1, result.newReleases.size)

        val uiState = HomeFeedUiState(
            quickPicks = result.quickPicks,
            forYou = result.forYou,
            newReleases = result.newReleases,
            isLoading = false
        )
        assertFalse(uiState.isLoading)
        assertNull(uiState.errorMessage)
        assertEquals("Quick Pick", uiState.quickPicks.first().title)
    }

    @Test
    fun homeFeedRegionResolutionMapsDeviceCountryAndAppLanguage() {
        val repo = com.example.data.YouTubeRepository()
        assertEquals("TR" to "tr", repo.resolveRegionAndLanguage("tr", "TR"))
        assertEquals("TR" to "tr", repo.resolveRegionAndLanguage("tr", "US"))
        assertEquals("DE" to "tr", repo.resolveRegionAndLanguage("tr", "DE"))
        assertEquals("SA" to "ar", repo.resolveRegionAndLanguage("ar", ""))
        assertEquals("ES" to "es", repo.resolveRegionAndLanguage("es", ""))
        assertEquals("RU" to "ru", repo.resolveRegionAndLanguage("ru", "US"))
        assertEquals("US" to "en", repo.resolveRegionAndLanguage("en", "US"))
    }

    @Test
    fun homeFeedMusicFilterKeepsMusicAndRejectsMoviesTrailersAndTvShows() {
        val repo = com.example.data.YouTubeRepository()
        assertTrue(
            repo.isLikelyMusicTrack(
                title = "Tarkan - Şımarık (Official Video)",
                channelName = "TarkanVEVO",
                durationSeconds = 215L
            )
        )
        assertTrue(
            repo.isLikelyMusicTrack(
                title = "Midnight Echoes (Acoustic Live Cover)",
                channelName = "Aura Sessions",
                durationSeconds = 240L
            )
        )
        assertTrue(
            repo.isLikelyMusicTrack(
                title = "New Instrumental Track",
                channelName = "Indie Artist",
                durationSeconds = 190L,
                descriptionOrCategory = "Music"
            )
        )
        assertFalse(
            repo.isLikelyMusicTrack(
                title = "Dune: Part Two | Official Trailer",
                channelName = "Warner Bros. Pictures",
                durationSeconds = 185L
            )
        )
        assertFalse(
            repo.isLikelyMusicTrack(
                title = "Yeni Dizi 15. Bölüm Fragmanı",
                channelName = "TV Kanal",
                durationSeconds = 95L
            )
        )
        assertFalse(
            repo.isLikelyMusicTrack(
                title = "Best Comedy Sketch Compilation",
                channelName = "Comedy Hub",
                durationSeconds = 320L
            )
        )
        assertFalse(
            repo.isLikelyMusicTrack(
                title = "Full Action Movie HD",
                channelName = "Cinema Club",
                durationSeconds = 5400L
            )
        )
    }

    @Test
    fun ipCountryResolutionOverridesLocaleAndFallsBackToGlobal() {
        val repo = com.example.data.YouTubeRepository()
        assertEquals("DE" to "en", repo.resolveRegionAndLanguage("en", "US", ipCountryOverride = "DE"))
        assertEquals("TR" to "en", repo.resolveRegionAndLanguage("en", "", ipCountryOverride = "TR"))
        assertEquals("US" to "en", repo.resolveRegionAndLanguage("en", "", ipCountryOverride = null))
        assertEquals("DE" to "de", repo.resolveRegionAndLanguage("de", "", ipCountryOverride = null))
    }

    @Test
    fun genreBasedForYouDetectsSameGenreAndExcludesSearchedArtist() {
        val repo = com.example.data.YouTubeRepository()
        val tarkanPlan = repo.detectGenreAndSimilarArtists("Tarkan")
        assertEquals("turkish_pop", tarkanPlan?.genreId)
        assertEquals("Tarkan", tarkanPlan?.matchedArtist)
        assertTrue(tarkanPlan?.similarArtists?.contains("Sezen Aksu") == true)
        assertTrue(tarkanPlan?.similarArtists?.contains("Ajda Pekkan") == true)
        assertFalse(tarkanPlan?.similarArtists?.contains("Tarkan") == true)

        val dumanPlan = repo.detectGenreAndSimilarArtists("duman yürekten")
        assertEquals("turkish_rock", dumanPlan?.genreId)
        assertTrue(dumanPlan?.similarArtists?.contains("Mor ve Ötesi") == true)
        assertFalse(dumanPlan?.similarArtists?.contains("Duman") == true)

        val unknownPlan = repo.detectGenreAndSimilarArtists("completely unknown local sound 999")
        assertNull(unknownPlan)
    }

    @Test
    fun homeFeedInfiniteScrollStateAndSectionTypesTrackPaginationFlags() {
        val state = HomeFeedUiState(
            isLoadingQuickPicksMore = true,
            canLoadMoreQuickPicks = true,
            canLoadMoreForYou = false
        )
        assertTrue(state.isLoadingQuickPicksMore)
        assertFalse(state.isLoadingForYouMore)
        assertTrue(state.canLoadMoreQuickPicks)
        assertFalse(state.canLoadMoreForYou)
        assertEquals(4, com.example.data.HomeFeedSectionType.entries.size)
    }

    @Test
    fun libraryTrackDeleteConfirmationAndCollectionKeyMatching() {
        val dummyItem = com.example.data.DownloadedMediaItem(
            id = "ms_a_101",
            displayName = "Test Song.mp3",
            filePath = "/storage/emulated/0/Music/Aura/Test Song.mp3",
            sizeBytes = 4_200_000L,
            durationMs = 195_000L,
            mediaType = com.example.data.MediaType.AUDIO,
            mimeType = "audio/mpeg",
            contentUri = android.net.Uri.EMPTY,
            fileUri = null
        )

        val defaultSheets = ActionSheetsUiState()
        assertNull(defaultSheets.deleteConfirmLibraryItem)

        val confirming = defaultSheets.copy(deleteConfirmLibraryItem = dummyItem)
        assertEquals(dummyItem, confirming.deleteConfirmLibraryItem)

        val trackRef = dummyItem.toTrackRef("Aura")
        val keysToRemove = setOf(dummyItem.filePath, dummyItem.id)
        assertTrue(trackRef.key in keysToRemove || trackRef.localFilePath in keysToRemove)
    }
}
