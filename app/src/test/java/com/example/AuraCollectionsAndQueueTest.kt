package com.example

import com.example.data.AuraPlaylist
import com.example.data.AuraTrackRef
import com.example.data.DownloadedMediaItem
import com.example.data.MediaType
import com.example.data.YouTubeTrackResult
import com.example.data.toTrackRef
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Favori ve çalma listesi modellerinin dönüşüm ve JSON serileştirme doğruluğunu test eder.
 */
class AuraCollectionsAndQueueTest {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun `YouTubeTrackResult toTrackRef maps watchUrl as stable key and durationMs`() {
        val yt = YouTubeTrackResult(
            id = "abc123",
            title = "Aura Night Drive",
            channelName = "Aura Studio",
            durationSeconds = 215L,
            thumbnailUrl = "https://img.example.com/1.jpg",
            videoWatchUrl = "https://www.youtube.com/watch?v=abc123"
        )
        val ref = yt.toTrackRef()
        assertEquals("https://www.youtube.com/watch?v=abc123", ref.key)
        assertEquals("Aura Night Drive", ref.title)
        assertEquals("Aura Studio", ref.channelName)
        assertEquals(215_000L, ref.durationMs)
        assertNull(ref.localFilePath)
    }

    @Test
    fun `DownloadedMediaItem toTrackRef maps filePath as stable key`() {
        val item = DownloadedMediaItem(
            id = "local_1",
            displayName = "Midnight Echo.mp3",
            filePath = "/storage/emulated/0/Music/Aura/Midnight Echo.mp3",
            sizeBytes = 4_200_000L,
            durationMs = 180_000L,
            mediaType = MediaType.AUDIO,
            mimeType = "audio/mpeg",
            contentUri = null,
            fileUri = null
        )
        val ref = item.toTrackRef("Aura Kütüphanesi")
        assertEquals(item.filePath, ref.key)
        assertEquals("Midnight Echo", ref.title)
        assertEquals("Aura Kütüphanesi", ref.channelName)
        assertEquals(180_000L, ref.durationMs)
        assertEquals(item.filePath, ref.localFilePath)
    }

    @Test
    fun `AuraPlaylist and AuraTrackRef survive JSON serialization roundtrip`() {
        val track = AuraTrackRef(
            key = "https://www.youtube.com/watch?v=xyz",
            title = "Track One",
            channelName = "Artist",
            durationMs = 123_000L,
            thumbnailUrl = "https://img.example.com/x.jpg",
            videoWatchUrl = "https://www.youtube.com/watch?v=xyz"
        )
        val playlist = AuraPlaylist(
            id = "pl_1",
            name = "Gece Listesi",
            tracks = listOf(track),
            createdAtMs = 1_700_000_000_000L
        )
        val encoded = json.encodeToString(listOf(playlist))
        val decoded = json.decodeFromString<List<AuraPlaylist>>(encoded)
        assertEquals(1, decoded.size)
        assertEquals("Gece Listesi", decoded.first().name)
        assertEquals(track, decoded.first().tracks.first())
    }
}
