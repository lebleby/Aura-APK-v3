package com.example

import com.example.data.DownloaderImpl
import com.example.data.YouTubeRepository
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.schabi.newpipe.extractor.NewPipe

/**
 * YouTube akış çözümleme, Innertube yedekleri, Piped/Invidious loglama ve son çare kontrollerini test eder.
 */
class YouTubeStreamExtractionTest {

    @Test
    fun `NewPipe initializes with DownloaderImpl`() {
        YouTubeRepository.ensureInitialized()
        assertTrue(NewPipe.getDownloader() is DownloaderImpl)
    }

    @Test
    fun `Innertube ANDROID_TESTSUITE request body contains expected client fields`() {
        val repo = YouTubeRepository()
        val body = repo.buildInnertubeRequestBody(
            videoId = "dQw4w9WgXcQ",
            client = YouTubeRepository.InnertubeClient.ANDROID_TESTSUITE
        )
        val client = body["context"]!!.jsonObject["client"]!!.jsonObject
        assertEquals("ANDROID_TESTSUITE", client["clientName"]!!.jsonPrimitive.content)
        assertEquals("1.9", client["clientVersion"]!!.jsonPrimitive.content)
        assertEquals(30, client["androidSdkVersion"]!!.jsonPrimitive.intOrNull)
        assertEquals("dQw4w9WgXcQ", body["videoId"]!!.jsonPrimitive.content)
    }

    @Test
    fun `parsePlayerResponseStreams extracts progressive audio and muxed video streams`() {
        val repo = YouTubeRepository()
        val sampleJson = """
            {
              "playabilityStatus": { "status": "OK" },
              "streamingData": {
                "adaptiveFormats": [
                  {
                    "mimeType": "audio/mp4; codecs=\"mp4a.40.2\"",
                    "bitrate": 129500,
                    "url": "https://rr1---sn-test.googlevideo.com/videoplayback?mime=audio/mp4"
                  },
                  {
                    "mimeType": "audio/webm",
                    "bitrate": 160000,
                    "url": "https://www.youtube.com/watch?v=invalid"
                  }
                ],
                "formats": [
                  {
                    "mimeType": "video/mp4; codecs=\"avc1.64001F, mp4a.40.2\"",
                    "qualityLabel": "720p",
                    "height": 720,
                    "url": "https://rr1---sn-test.googlevideo.com/videoplayback?itag=22"
                  }
                ]
              }
            }
        """.trimIndent()

        val (audio, video) = repo.parsePlayerResponseStreams(sampleJson, "UnitTest")
        assertEquals(1, audio.size)
        assertEquals("m4a", audio.first().fileExtension)
        assertEquals(129, audio.first().averageBitrateKbps)
        assertEquals(1, video.size)
        assertEquals("720p", video.first().resolutionLabel)
    }

    @Test
    fun `extractDirectAudioStream on popular music videos either resolves direct stream or reports Turkish IP block error`() = runBlocking {
        val repo = YouTubeRepository()
        val popularUrls = listOf(
            "https://www.youtube.com/watch?v=dQw4w9WgXcQ",
            "https://www.youtube.com/watch?v=kJQP7kiw5Fk"
        )

        for (watchUrl in popularUrls) {
            val result = runCatching {
                repo.extractDirectAudioStream(videoWatchUrl = watchUrl, targetBitrateKbps = 192)
            }
            if (result.isSuccess) {
                val stream = result.getOrThrow()
                println("DIAGNOSTIC SUCCESS [$watchUrl]: ${stream.url.take(100)}")
                assertTrue(stream.url.startsWith("http"))
                assertFalse(stream.url.contains("youtube.com/watch"))
            } else {
                val err = result.exceptionOrNull()
                println("DIAGNOSTIC FAILURE [$watchUrl]: ${err?.message}")
                assertEquals(YouTubeRepository.IP_BLOCKED_TURKISH_MESSAGE, err?.message)
            }
        }
    }

    @Test
    fun `extractBalancedPlayerJsonFromHtml parses nested player response cleanly`() {
        val repo = YouTubeRepository()
        val sampleHtml = """
            <html><head><script>
            var ytInitialPlayerResponse = {"playabilityStatus":{"status":"OK","reason":"\"quoted\" } brace"},"streamingData":{"formats":[]}};
            var otherData = 123;
            </script></head></html>
        """.trimIndent()

        val extracted = repo.extractBalancedPlayerJsonFromHtml(sampleHtml)
        assertTrue(extracted != null && extracted.startsWith("{") && extracted.endsWith("}"))
        val jsonObj = kotlinx.serialization.json.Json.parseToJsonElement(extracted!!).jsonObject
        assertEquals("OK", jsonObj["playabilityStatus"]!!.jsonObject["status"]!!.jsonPrimitive.content)
    }
}
