package com.example.data

import android.annotation.SuppressLint
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.View
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.schabi.newpipe.extractor.NewPipe
import org.schabi.newpipe.extractor.Page
import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.localization.ContentCountry
import org.schabi.newpipe.extractor.localization.Localization
import org.schabi.newpipe.extractor.search.SearchExtractor
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeTrendingMusicLinkHandlerFactory
import org.schabi.newpipe.extractor.stream.AudioStream
import org.schabi.newpipe.extractor.stream.DeliveryMethod
import org.schabi.newpipe.extractor.stream.StreamInfoItem
import org.schabi.newpipe.extractor.stream.StreamType
import org.schabi.newpipe.extractor.stream.VideoStream
import java.net.URI
import java.net.URLDecoder
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.coroutines.resume
import kotlin.math.abs

/**
 * YouTube arama, öneri getirme, sayfalama ve doğrudan medya akışı çözümleme deposu.
 * NewPipeExtractor + DownloaderImpl kullanır; başarısız olursa Innertube istemcileri, Piped/Invidious
 * ve son çare olarak ANDROID_TESTSUITE + WebView üzerinden akış çıkarmayı dener.
 */
class YouTubeRepository(private val context: Context? = null) {

    companion object {
        private const val TAG = "YouTubeRepository"
        const val IP_BLOCKED_TURKISH_MESSAGE =
            "İndirme başarısız. Lütfen farklı bir ağ deneyin."

        data class CachedAudio(val stream: DirectAudioStream, val timestampMs: Long = System.currentTimeMillis())
        data class CachedVideo(val options: List<VideoResolutionOption>, val timestampMs: Long = System.currentTimeMillis())

        const val CACHE_TTL_MS = 5 * 60 * 1000L // 5 dakika bellek önbelleği süresi
        private const val IP_COUNTRY_CACHE_TTL_MS = 30 * 60 * 1000L // 30 dakika IP ülke önbelleği

        private val audioCache = java.util.concurrent.ConcurrentHashMap<String, CachedAudio>()
        private val videoCache = java.util.concurrent.ConcurrentHashMap<String, CachedVideo>()
        private val visitorDataCache = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()
        private val pipedInstancesCache = java.util.concurrent.ConcurrentHashMap<String, Pair<List<String>, Long>>()
        private val invidiousInstancesCache = java.util.concurrent.ConcurrentHashMap<String, Pair<List<String>, Long>>()
        private val ipCountryCache = java.util.concurrent.ConcurrentHashMap<String, Pair<String, Long>>()

        /**
         * Tür bazlı öneri motoru için sanatçı ve tür tanımı.
         */
        internal data class GenreDefinition(
            val id: String,
            val artists: List<String>,
            val keywords: List<String>,
            val fallbackQuery: String
        )

        /**
         * Tespit edilen müzik türü ve aynı türden benzer sanatçı öneri planı.
         */
        internal data class GenreRecommendationPlan(
            val genreId: String,
            val matchedArtist: String?,
            val similarArtists: List<String>,
            val genreFallbackQuery: String
        )

        private val MUSIC_GENRES = listOf(
            GenreDefinition(
                id = "turkish_pop",
                artists = listOf(
                    "Tarkan", "Sezen Aksu", "Ajda Pekkan", "Kenan Doğulu", "Sertab Erener",
                    "Mabel Matiz", "Mustafa Sandal", "Edis", "Sıla", "Gülşen",
                    "Hande Yener", "Hadise", "Simge", "Zeynep Bastık", "Murat Boz",
                    "Nilüfer", "Aleyna Tilki", "Buray", "İrem Derici", "Oğuzhan Koç",
                    "Serdar Ortaç", "Yalın", "Demet Akalın", "Melek Mosso", "Mert Demir"
                ),
                keywords = listOf("turkish pop", "türkçe pop", "turkce pop", "pop müzik"),
                fallbackQuery = "türkçe pop hit şarkılar"
            ),
            GenreDefinition(
                id = "turkish_rock",
                artists = listOf(
                    "Duman", "Mor ve Ötesi", "maNga", "Teoman", "Şebnem Ferah",
                    "Athena", "Pinhani", "Yüksek Sadakat", "Adamlar", "Madrigal",
                    "Yüzyüzeyken Konuşuruz", "Emre Aydın", "Haluk Levent", "Kıraç",
                    "Seksendört", "Gripin", "Model", "Manga", "Büyük Ev Ablukada", "Dolu Kadehi Ters Tut"
                ),
                keywords = listOf("turkish rock", "türkçe rock", "anadolu rock", "alternatif rock", "türkçe alternatif"),
                fallbackQuery = "türkçe rock alternatif şarkılar"
            ),
            GenreDefinition(
                id = "turkish_rap",
                artists = listOf(
                    "Ceza", "Sagopa Kajmer", "Ezhel", "Motive", "Sefo",
                    "Gazapizm", "Norm Ender", "Uzi", "Lvbel C5", "Blok3",
                    "Çakal", "Şehinşah", "Ben Fero", "Murda", "Fuchs",
                    "Allame", "Hidra", "Patron", "Ati242", "Reckol"
                ),
                keywords = listOf("turkish rap", "türkçe rap", "hip hop türkiye", "trap türkiye"),
                fallbackQuery = "türkçe rap hit parçalar"
            ),
            GenreDefinition(
                id = "turkish_arabesk",
                artists = listOf(
                    "Müslüm Gürses", "İbrahim Tatlıses", "Ferdi Tayfur", "Orhan Gencebay",
                    "Yıldız Tilbe", "Ebru Gündeş", "Sibel Can", "Hakan Altun",
                    "Cengiz Kurtoğlu", "Ümit Besen", "Kibariye", "Bülent Ersoy", "Bergen"
                ),
                keywords = listOf("arabesk", "fantazi", "taverna", "damar şarkılar"),
                fallbackQuery = "arabesk fantazi hit şarkılar"
            ),
            GenreDefinition(
                id = "turkish_folk",
                artists = listOf(
                    "Barış Manço", "Cem Karaca", "Erkin Koray", "Selda Bağcan",
                    "Neşet Ertaş", "Ahmet Kaya", "Zülfü Livaneli", "Kazım Koyuncu",
                    "Musa Eroğlu", "Aşık Veysel", "Volkan Konak", "Edip Akbayram"
                ),
                keywords = listOf("türkü", "halk müziği", "özgün müzik", "anadolu"),
                fallbackQuery = "anadolu müzik türkü seçkisi"
            ),
            GenreDefinition(
                id = "global_pop",
                artists = listOf(
                    "Taylor Swift", "Dua Lipa", "The Weeknd", "Ariana Grande",
                    "Billie Eilish", "Ed Sheeran", "Bruno Mars", "Harry Styles",
                    "Olivia Rodrigo", "Lady Gaga", "Adele", "Justin Bieber",
                    "Sabrina Carpenter", "Coldplay", "Imagine Dragons", "Katy Perry", "Shawn Mendes"
                ),
                keywords = listOf("pop music", "synthpop", "dance pop", "billboard pop", "top pop"),
                fallbackQuery = "global pop hits official audio"
            ),
            GenreDefinition(
                id = "global_rock_metal",
                artists = listOf(
                    "Metallica", "Linkin Park", "Arctic Monkeys", "Nirvana",
                    "Queen", "Radiohead", "Red Hot Chili Peppers", "Foo Fighters",
                    "AC/DC", "Pink Floyd", "Green Day", "Muse",
                    "System Of A Down", "Iron Maiden", "Pearl Jam", "The Strokes"
                ),
                keywords = listOf("rock", "metal", "heavy metal", "grunge", "indie rock", "hard rock", "punk"),
                fallbackQuery = "classic & modern rock hits"
            ),
            GenreDefinition(
                id = "global_hiphop_rnb",
                artists = listOf(
                    "Eminem", "Kendrick Lamar", "Drake", "Travis Scott",
                    "SZA", "Rihanna", "Kanye West", "2Pac",
                    "Snoop Dogg", "Frank Ocean", "J. Cole", "Post Malone", "Metro Boomin"
                ),
                keywords = listOf("hip hop", "hip-hop", "rap", "r&b", "rnb", "trap", "soul"),
                fallbackQuery = "hip hop rnb hits official audio"
            ),
            GenreDefinition(
                id = "electronic_dance",
                artists = listOf(
                    "Calvin Harris", "Daft Punk", "Avicii", "Martin Garrix",
                    "David Guetta", "Tiësto", "Fred again", "Disclosure",
                    "Kygo", "Zedd", "Skrillex", "Armin van Buuren", "Alan Walker"
                ),
                keywords = listOf("edm", "electronic", "techno", "house", "trance", "synthwave", "lofi", "lo-fi"),
                fallbackQuery = "electronic dance house music mix"
            ),
            GenreDefinition(
                id = "arabic_pop_tarab",
                artists = listOf(
                    "Amr Diab", "Nancy Ajram", "Elissa", "Tamer Hosny",
                    "Sherine", "Fairuz", "Kadim Al Sahir", "Wael Kfoury",
                    "Assala", "Hussain Al Jassmi", "Ragheb Alama", "Myriam Fares",
                    "عمرو دياب", "نانسي عجرم", "إليسا", "فيروز", "تامر حسني", "شيرين", "كاظم الساهر"
                ),
                keywords = listOf("arabic pop", "tarab", "طرب", "أغاني عربية", "موسيقى عربية"),
                fallbackQuery = "أغاني عربية طرب وموسيقى"
            ),
            GenreDefinition(
                id = "latin_pop_reggaeton",
                artists = listOf(
                    "Bad Bunny", "Shakira", "Karol G", "J Balvin",
                    "Rosalía", "Rauw Alejandro", "Maluma", "Daddy Yankee",
                    "Feid", "Ozuna", "Enrique Iglesias", "Luis Fonsi"
                ),
                keywords = listOf("reggaeton", "latin", "urbano", "bachata", "salsa", "música latina"),
                fallbackQuery = "latin pop reggaeton hits"
            ),
            GenreDefinition(
                id = "german_music",
                artists = listOf(
                    "Apache 207", "Nina Chuba", "Cro", "Mark Forster",
                    "Luciano", "Rammstein", "Helene Fischer", "Peter Fox",
                    "Sido", "Alligatoah", "Herbert Grönemeyer"
                ),
                keywords = listOf("deutschrap", "deutschpop", "schlager", "german pop"),
                fallbackQuery = "deutschpop deutschrap hits"
            ),
            GenreDefinition(
                id = "russian_music",
                artists = listOf(
                    "Miyagi", "Баста", "Zivert", "Макс Корж",
                    "Anna Asti", "Егор Крид", "Мот", "JONY", "Кино", "Земфира"
                ),
                keywords = listOf("russian pop", "русский рэп", "русская музыка", "русский рок"),
                fallbackQuery = "популярная русская музыка хиты"
            ),
            GenreDefinition(
                id = "jazz_blues_classical",
                artists = listOf(
                    "Miles Davis", "John Coltrane", "Frank Sinatra", "Norah Jones",
                    "Nina Simone", "Chet Baker", "Ludovico Einaudi", "Fazıl Say", "Yiruma"
                ),
                keywords = listOf("jazz", "blues", "classical", "piano", "instrumental", "caz", "klasik müzik"),
                fallbackQuery = "jazz instrumental piano classics"
            )
        )

        fun cacheAudioStream(videoWatchUrl: String, stream: DirectAudioStream) {
            audioCache[videoWatchUrl] = CachedAudio(stream, System.currentTimeMillis())
        }

        fun cacheVideoStream(videoWatchUrl: String, options: List<VideoResolutionOption>) {
            videoCache[videoWatchUrl] = CachedVideo(options, System.currentTimeMillis())
        }

        fun getCachedAudioStream(videoWatchUrl: String): DirectAudioStream? {
            val cached = audioCache[videoWatchUrl] ?: return null
            if (System.currentTimeMillis() - cached.timestampMs < CACHE_TTL_MS) {
                return cached.stream
            }
            audioCache.remove(videoWatchUrl)
            return null
        }

        fun getCachedVideoStream(videoWatchUrl: String): List<VideoResolutionOption>? {
            val cached = videoCache[videoWatchUrl] ?: return null
            if (System.currentTimeMillis() - cached.timestampMs < CACHE_TTL_MS) {
                return cached.options
            }
            videoCache.remove(videoWatchUrl)
            return null
        }

        /**
         * Belirli bir video için önbellekteki ses/video akışı URL'lerini temizler (örn. HTTP 403 sonrası).
         */
        fun invalidateCachedStreams(videoWatchUrl: String) {
            audioCache.remove(videoWatchUrl)
            videoCache.remove(videoWatchUrl)
        }

        /**
         * YouTube izleme bağlantısından 11 karakterlik video kimliğini çıkarır.
         */
        fun extractYouTubeVideoId(watchUrl: String): String? {
            val uri = runCatching { URI(watchUrl) }.getOrNull() ?: return null
            val query = uri.rawQuery.orEmpty()
            if (query.isNotBlank()) {
                for (pair in query.split("&")) {
                    val eqIdx = pair.indexOf('=')
                    if (eqIdx > 0) {
                        val key = pair.substring(0, eqIdx)
                        if (key == "v") {
                            val value = runCatching {
                                URLDecoder.decode(pair.substring(eqIdx + 1), "UTF-8")
                            }.getOrNull()
                            if (!value.isNullOrBlank()) return value
                        }
                    }
                }
            }
            val segments = uri.path?.split("/")?.filter { it.isNotBlank() }.orEmpty()
            if (segments.isEmpty()) return null
            return when {
                uri.host?.contains("youtu.be") == true -> segments.firstOrNull()
                segments.contains("shorts") -> segments.getOrNull(segments.indexOf("shorts") + 1)
                segments.contains("embed") -> segments.getOrNull(segments.indexOf("embed") + 1)
                else -> segments.lastOrNull()
            }
        }

        private val initialized = AtomicBoolean(false)

        private val _lastStreamExtractionError = MutableStateFlow<String?>(null)
        val lastStreamExtractionError: StateFlow<String?> = _lastStreamExtractionError.asStateFlow()

        private val PIPED_INSTANCES = listOf(
            "https://pipedapi.kavin.rocks",
            "https://pipedapi.adminforge.de",
            "https://api.piped.private.coffee",
            "https://pipedapi.leptons.xyz",
            "https://pipedapi.darkness.services",
            "https://pipedapi.r4fo.com"
        )

        private val INVIDIOUS_INSTANCES = listOf(
            "https://inv.nadeko.net",
            "https://invidious.nerdvpn.de",
            "https://yewtu.be",
            "https://iv.datura.network",
            "https://invidious.privacyredirect.com",
            "https://invidious.fdn.fr"
        )

        private val jsonParser = Json { ignoreUnknownKeys = true }

        /**
         * Logcat kaydı düşer; JVM test ortamında stdout üzerinden tanılama çıktısı üretir.
         */
        private fun logInfo(msg: String) {
            if (Log.i(TAG, msg) == 0) println("I/$TAG: $msg")
        }

        private fun logDebug(msg: String) {
            if (Log.d(TAG, msg) == 0) println("D/$TAG: $msg")
        }

        private fun logWarn(msg: String) {
            if (Log.w(TAG, msg) == 0) println("W/$TAG: $msg")
        }

        private fun logError(msg: String, throwable: Throwable? = null) {
            val written = if (throwable != null) Log.e(TAG, msg, throwable) else Log.e(TAG, msg)
            if (written == 0) {
                println("E/$TAG: $msg")
                throwable?.printStackTrace(System.out)
            }
        }

        /**
         * NewPipeExtractor kütüphanesini DownloaderImpl ile tek seferlik güvenli biçimde başlatır.
         */
        fun ensureInitialized() {
            if (initialized.compareAndSet(false, true)) {
                val downloader = DownloaderImpl.init(AuraHttpClientProvider.newPipeClient)
                NewPipe.init(downloader, Localization("TR", "tr"))
                logInfo("NewPipe.init() DownloaderImpl ile başlatıldı.")
            }
        }
    }

    private var activeSearchExtractor: SearchExtractor? = null

    private sealed class SectionContinuation {
        data class KioskPage(
            val kioskId: String,
            val localization: Localization,
            val contentCountry: ContentCountry,
            val nextPage: Page,
            val requirePositiveMusicSignal: Boolean
        ) : SectionContinuation()

        data class SearchPage(
            val query: String,
            val contentFilters: List<String>,
            val localization: Localization,
            val contentCountry: ContentCountry,
            val nextPage: Page,
            val requirePositiveMusicSignal: Boolean,
            val excludedArtists: List<String> = emptyList()
        ) : SectionContinuation()

        data class QuerySeed(
            val query: String,
            val localization: Localization,
            val contentCountry: ContentCountry,
            val excludedArtists: List<String> = emptyList()
        ) : SectionContinuation()
    }

    private data class KioskFetchOutcome(
        val tracks: List<YouTubeTrackResult>,
        val nextPage: Page?
    )

    private data class SearchFetchOutcome(
        val tracks: List<YouTubeTrackResult>,
        val nextPage: Page?,
        val usedFilters: List<String>,
        val requirePositiveMusicSignal: Boolean
    )

    private val sectionLocks = mapOf(
        HomeFeedSectionType.QUICK_PICKS to Any(),
        HomeFeedSectionType.FOR_YOU to Any(),
        HomeFeedSectionType.NEW_RELEASES to Any(),
        HomeFeedSectionType.SIMILAR_ARTISTS to Any()
    )
    private val sectionContinuations = mapOf(
        HomeFeedSectionType.QUICK_PICKS to java.util.ArrayDeque<SectionContinuation>(),
        HomeFeedSectionType.FOR_YOU to java.util.ArrayDeque<SectionContinuation>(),
        HomeFeedSectionType.NEW_RELEASES to java.util.ArrayDeque<SectionContinuation>(),
        HomeFeedSectionType.SIMILAR_ARTISTS to java.util.ArrayDeque<SectionContinuation>()
    )
    private val sectionSeenUrls = mapOf(
        HomeFeedSectionType.QUICK_PICKS to HashSet<String>(),
        HomeFeedSectionType.FOR_YOU to HashSet<String>(),
        HomeFeedSectionType.NEW_RELEASES to HashSet<String>(),
        HomeFeedSectionType.SIMILAR_ARTISTS to HashSet<String>()
    )

    /**
     * Verilen sorgu için YouTube arama önerilerini getirir.
     */
    suspend fun getSearchSuggestions(query: String): List<String> = withContext(Dispatchers.IO) {
        if (query.isBlank()) return@withContext emptyList()
        ensureInitialized()
        runCatching {
            ServiceList.YouTube.suggestionExtractor.suggestionList(query.trim())
        }.getOrElse { err ->
            Log.w(TAG, "Öneriler alınamadı: ${err.message}")
            emptyList()
        }
    }

    /**
     * İlk arama sayfasını çeker ve sonraki sayfa belirteciyle birlikte döner.
     */
    suspend fun search(query: String): SearchPageResult = withContext(Dispatchers.IO) {
        ensureInitialized()
        val extractor = ServiceList.YouTube.getSearchExtractor(query.trim())
        extractor.fetchPage()
        activeSearchExtractor = extractor

        val initialPage = extractor.initialPage
        val tracks = mapStreamItems(initialPage.items)
        val nextPage = if (initialPage.hasNextPage()) initialPage.nextPage else null
        SearchPageResult(items = tracks, nextPage = nextPage)
    }

    /**
     * Mevcut arama için getNextPage() / getPage() üzerinden sonraki sonuç sayfasını getirir.
     */
    suspend fun fetchNextPage(query: String, nextPage: Page): SearchPageResult = withContext(Dispatchers.IO) {
        ensureInitialized()
        val extractor = activeSearchExtractor
            ?: ServiceList.YouTube.getSearchExtractor(query.trim()).also {
                it.fetchPage()
                activeSearchExtractor = it
            }

        val pageResult = extractor.getPage(nextPage)
        val tracks = mapStreamItems(pageResult.items)
        val followingPage = if (pageResult.hasNextPage()) pageResult.nextPage else null
        SearchPageResult(items = tracks, nextPage = followingPage)
    }

    /**
     * Hafif IP konum servislerinden kullanıcının 2 harfli ülke kodunu (TR, US, DE vb.) belirler ve 30 dk önbelleğe alır.
     */
    private suspend fun detectCountryCodeFromIp(): String? {
        val now = System.currentTimeMillis()
        ipCountryCache["country"]?.let { (cachedCode, ts) ->
            if (now - ts < IP_COUNTRY_CACHE_TTL_MS && cachedCode.length == 2) {
                return cachedCode
            }
        }
        val detected = withTimeoutOrNull(1800L) {
            withContext(Dispatchers.IO) {
                val jsonCandidate = runCatching {
                    val req = Request.Builder()
                        .url("https://api.country.is/")
                        .header("User-Agent", AuraHttpClientProvider.USER_AGENT)
                        .build()
                    AuraHttpClientProvider.fastProxyProbeClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val body = resp.body?.string().orEmpty()
                        val code = jsonParser.parseToJsonElement(body).asObjectOrNull()
                            ?.optString("country")
                            ?.trim()
                            ?.uppercase(Locale.ROOT)
                        code?.takeIf { it.length == 2 && it.all { ch -> ch in 'A'..'Z' } }
                    }
                }.getOrNull()
                if (jsonCandidate != null) return@withContext jsonCandidate

                runCatching {
                    val req = Request.Builder()
                        .url("https://ipapi.co/country/")
                        .header("User-Agent", AuraHttpClientProvider.USER_AGENT)
                        .build()
                    AuraHttpClientProvider.fastProxyProbeClient.newCall(req).execute().use { resp ->
                        if (!resp.isSuccessful) return@use null
                        val code = resp.body?.string().orEmpty().trim().uppercase(Locale.ROOT)
                        code.takeIf { it.length == 2 && it.all { ch -> ch in 'A'..'Z' } }
                    }
                }.getOrNull()
            }
        }
        if (detected != null) {
            ipCountryCache["country"] = detected to now
        }
        return detected
    }

    /**
     * IP ülke kodu, cihaz yerel ayarı ve tercih edilen uygulama diline göre (ülkeKodu, dilKodu) çiftini çözer.
     * Bölge belirlenemezse küresel varsayılan ("US") değerine geri döner.
     */
    internal fun resolveRegionAndLanguage(
        preferredLanguageCode: String? = null,
        deviceCountryOverride: String? = null,
        ipCountryOverride: String? = null
    ): Pair<String, String> {
        val lang = preferredLanguageCode?.trim()?.lowercase(Locale.ROOT)?.takeIf { it.isNotBlank() }
            ?: Locale.getDefault().language.lowercase(Locale.ROOT).ifBlank { "en" }

        val validIpCountry = ipCountryOverride
            ?.trim()
            ?.uppercase(Locale.ROOT)
            ?.takeIf { it.length == 2 && it.all { ch -> ch in 'A'..'Z' } }

        val rawDeviceCountry = (deviceCountryOverride ?: Locale.getDefault().country)
            .trim()
            .uppercase(Locale.ROOT)
        val validDeviceCountry = rawDeviceCountry.takeIf { it.length == 2 && it.all { ch -> ch in 'A'..'Z' } }

        val mappedByLang = when (lang) {
            "tr" -> "TR"
            "ar" -> "SA"
            "es" -> "ES"
            "ru" -> "RU"
            "de" -> "DE"
            else -> "US"
        }

        val country = when {
            validIpCountry != null -> validIpCountry
            validDeviceCountry == null -> mappedByLang
            validDeviceCountry == "US" && lang in setOf("tr", "ar", "ru") -> mappedByLang
            else -> validDeviceCountry
        }
        return country to lang
    }

    /**
     * Ana Sayfa için YouTube Music tarzı "Hızlı Seçimler", "Senin İçin" ve "Yeni Çıkanlar" önerilerini yükler
     * ve her bölüm için sonsuz kaydırma (infinite scroll) devam kuyruklarını hazırlar.
     */
    suspend fun loadHomeFeed(
        searchHistoryQueries: List<String> = emptyList(),
        favorites: List<AuraTrackRef> = emptyList(),
        recentlyPlayed: List<AuraTrackRef> = emptyList(),
        discoveryMode: Boolean = false,
        preferredLanguageCode: String? = null
    ): HomeFeedResult = withContext(Dispatchers.IO) {
        ensureInitialized()
        val ipCountry = detectCountryCodeFromIp()
        val (countryCode, langCode) = resolveRegionAndLanguage(
            preferredLanguageCode = preferredLanguageCode,
            ipCountryOverride = ipCountry
        )
        val localization = Localization(countryCode, langCode)
        val contentCountry = ContentCountry(countryCode)

        resetSectionPaginationState()

        coroutineScope {
            val quickPicksDeferred = async {
                loadInitialQuickPicksSection(
                    localization = localization,
                    contentCountry = contentCountry,
                    langCode = langCode
                )
            }

            val forYouDeferred = async {
                loadInitialForYouSection(
                    searchHistoryQueries = searchHistoryQueries,
                    favorites = favorites,
                    recentlyPlayed = recentlyPlayed,
                    discoveryMode = discoveryMode,
                    localization = localization,
                    contentCountry = contentCountry,
                    langCode = langCode
                )
            }

            val newReleasesDeferred = async {
                loadInitialNewReleasesSection(
                    localization = localization,
                    contentCountry = contentCountry,
                    langCode = langCode
                )
            }

            val similarArtistsDeferred = async {
                loadInitialSimilarArtistsSection(
                    searchHistoryQueries = searchHistoryQueries,
                    favorites = favorites,
                    recentlyPlayed = recentlyPlayed,
                    localization = localization,
                    contentCountry = contentCountry
                )
            }

            val quickPicks = quickPicksDeferred.await()
            val forYou = forYouDeferred.await()
            val newReleases = newReleasesDeferred.await()
            val similarArtists = similarArtistsDeferred.await()

            if (quickPicks.isEmpty() && forYou.isEmpty() && newReleases.isEmpty() && similarArtists.isEmpty()) {
                throw IllegalStateException("Ana sayfa önerileri yüklenemedi.")
            }

            HomeFeedResult(
                quickPicks = quickPicks,
                forYou = forYou,
                newReleases = newReleases,
                similarArtists = similarArtists,
                quickPicksCanLoadMore = hasContinuations(HomeFeedSectionType.QUICK_PICKS),
                forYouCanLoadMore = hasContinuations(HomeFeedSectionType.FOR_YOU),
                newReleasesCanLoadMore = hasContinuations(HomeFeedSectionType.NEW_RELEASES),
                similarArtistsCanLoadMore = hasContinuations(HomeFeedSectionType.SIMILAR_ARTISTS)
            )
        }
    }

    /**
     * Kullanıcı yatay bir Ana Sayfa bölümünün sonuna kaydırdığında bir sonraki parça grubunu yükler.
     */
    suspend fun loadMoreHomeSection(
        sectionType: HomeFeedSectionType
    ): HomeSectionPageResult = withContext(Dispatchers.IO) {
        ensureInitialized()
        val accumulated = mutableListOf<YouTubeTrackResult>()
        var attempts = 0

        while (accumulated.size < 8 && attempts < 4) {
            val nextContinuation = popContinuation(sectionType) ?: break
            attempts++

            when (nextContinuation) {
                is SectionContinuation.KioskPage -> {
                    val pageResult = fetchKioskPageTracks(
                        kioskId = nextContinuation.kioskId,
                        localization = nextContinuation.localization,
                        contentCountry = nextContinuation.contentCountry,
                        page = nextContinuation.nextPage,
                        requirePositiveMusicSignal = nextContinuation.requirePositiveMusicSignal
                    )
                    val unique = filterAndRecordSeen(sectionType, pageResult.tracks)
                    accumulated.addAll(unique)
                    pageResult.nextPage?.let { following ->
                        pushContinuationFront(
                            sectionType,
                            nextContinuation.copy(nextPage = following)
                        )
                    }
                }
                is SectionContinuation.SearchPage -> {
                    val pageResult = fetchSearchPageTracks(
                        query = nextContinuation.query,
                        contentFilters = nextContinuation.contentFilters,
                        localization = nextContinuation.localization,
                        contentCountry = nextContinuation.contentCountry,
                        page = nextContinuation.nextPage,
                        requirePositiveMusicSignal = nextContinuation.requirePositiveMusicSignal
                    )
                    val filteredByArtist = filterOutExcludedArtists(
                        tracks = pageResult.tracks,
                        excludedArtists = nextContinuation.excludedArtists
                    )
                    val unique = filterAndRecordSeen(sectionType, filteredByArtist)
                    accumulated.addAll(unique)
                    pageResult.nextPage?.let { following ->
                        pushContinuationFront(
                            sectionType,
                            nextContinuation.copy(nextPage = following)
                        )
                    }
                }
                is SectionContinuation.QuerySeed -> {
                    val outcome = searchFeedQueryWithPage(
                        query = nextContinuation.query,
                        localization = nextContinuation.localization,
                        contentCountry = nextContinuation.contentCountry
                    )
                    val filteredByArtist = filterOutExcludedArtists(
                        tracks = outcome.tracks,
                        excludedArtists = nextContinuation.excludedArtists
                    )
                    val unique = filterAndRecordSeen(sectionType, filteredByArtist)
                    accumulated.addAll(unique)
                    outcome.nextPage?.let { following ->
                        pushContinuationFront(
                            sectionType,
                            SectionContinuation.SearchPage(
                                query = nextContinuation.query,
                                contentFilters = outcome.usedFilters,
                                localization = nextContinuation.localization,
                                contentCountry = nextContinuation.contentCountry,
                                nextPage = following,
                                requirePositiveMusicSignal = outcome.requirePositiveMusicSignal,
                                excludedArtists = nextContinuation.excludedArtists
                            )
                        )
                    }
                }
            }
        }

        HomeSectionPageResult(
            tracks = accumulated.distinctBy { it.videoWatchUrl },
            hasMore = hasContinuations(sectionType)
        )
    }

    private fun resetSectionPaginationState() {
        HomeFeedSectionType.entries.forEach { section ->
            synchronized(sectionLocks.getValue(section)) {
                sectionContinuations.getValue(section).clear()
                sectionSeenUrls.getValue(section).clear()
            }
        }
    }

    private fun hasContinuations(section: HomeFeedSectionType): Boolean {
        return synchronized(sectionLocks.getValue(section)) {
            sectionContinuations.getValue(section).isNotEmpty()
        }
    }

    private fun popContinuation(section: HomeFeedSectionType): SectionContinuation? {
        return synchronized(sectionLocks.getValue(section)) {
            sectionContinuations.getValue(section).pollFirst()
        }
    }

    private fun pushContinuationFront(section: HomeFeedSectionType, item: SectionContinuation) {
        synchronized(sectionLocks.getValue(section)) {
            sectionContinuations.getValue(section).addFirst(item)
        }
    }

    private fun enqueueContinuations(section: HomeFeedSectionType, items: List<SectionContinuation>) {
        if (items.isEmpty()) return
        synchronized(sectionLocks.getValue(section)) {
            val queue = sectionContinuations.getValue(section)
            items.forEach { queue.addLast(it) }
        }
    }

    private fun filterAndRecordSeen(
        section: HomeFeedSectionType,
        tracks: List<YouTubeTrackResult>
    ): List<YouTubeTrackResult> {
        if (tracks.isEmpty()) return emptyList()
        return synchronized(sectionLocks.getValue(section)) {
            val seen = sectionSeenUrls.getValue(section)
            val fresh = mutableListOf<YouTubeTrackResult>()
            for (track in tracks) {
                if (seen.add(track.videoWatchUrl)) {
                    fresh.add(track)
                }
            }
            fresh
        }
    }

    /**
     * "Hızlı Seçimler" bölümünü bölgesel NewPipeExtractor Trending/Music Charts ile yükler;
     * bölge belirlenemezse veya boş dönerse küresel trendlere geçer ve sonsuz kaydırma devamlarını sıraya ekler.
     */
    private fun loadInitialQuickPicksSection(
        localization: Localization,
        contentCountry: ContentCountry,
        langCode: String
    ): List<YouTubeTrackResult> {
        val section = HomeFeedSectionType.QUICK_PICKS
        val continuations = mutableListOf<SectionContinuation>()
        val collected = mutableListOf<YouTubeTrackResult>()

        val regionalMusic = fetchKioskTracks(
            kioskId = YoutubeTrendingMusicLinkHandlerFactory.KIOSK_ID,
            localization = localization,
            contentCountry = contentCountry,
            requirePositiveMusicSignal = false
        )
        collected.addAll(filterAndRecordSeen(section, regionalMusic.tracks))
        regionalMusic.nextPage?.let {
            continuations.add(
                SectionContinuation.KioskPage(
                    kioskId = YoutubeTrendingMusicLinkHandlerFactory.KIOSK_ID,
                    localization = localization,
                    contentCountry = contentCountry,
                    nextPage = it,
                    requirePositiveMusicSignal = false
                )
            )
        }

        // İlk satır 5-6 öğede kalmasın; bölgesel TrendingExtractor (müzik filtreli) ile zenginleştir
        if (collected.size < 16) {
            val regionalTrending = fetchKioskTracks(
                kioskId = "Trending",
                localization = localization,
                contentCountry = contentCountry,
                requirePositiveMusicSignal = true
            )
            collected.addAll(filterAndRecordSeen(section, regionalTrending.tracks))
            regionalTrending.nextPage?.let {
                continuations.add(
                    SectionContinuation.KioskPage(
                        kioskId = "Trending",
                        localization = localization,
                        contentCountry = contentCountry,
                        nextPage = it,
                        requirePositiveMusicSignal = true
                    )
                )
            }
        }

        // Bölgesel trend yetersizse veya başarısızsa küresel trende (US/en) düş
        if (collected.size < 12 && !contentCountry.countryCode.equals("US", ignoreCase = true)) {
            val globalLoc = Localization("US", "en")
            val globalCountry = ContentCountry("US")
            val globalMusic = fetchKioskTracks(
                kioskId = YoutubeTrendingMusicLinkHandlerFactory.KIOSK_ID,
                localization = globalLoc,
                contentCountry = globalCountry,
                requirePositiveMusicSignal = false
            )
            collected.addAll(filterAndRecordSeen(section, globalMusic.tracks))
            globalMusic.nextPage?.let {
                continuations.add(
                    SectionContinuation.KioskPage(
                        kioskId = YoutubeTrendingMusicLinkHandlerFactory.KIOSK_ID,
                        localization = globalLoc,
                        contentCountry = globalCountry,
                        nextPage = it,
                        requirePositiveMusicSignal = false
                    )
                )
            }
        }

        // Kiosk sonuçları az dönerse veya sayfa sonuna ulaşılırsa yerel + küresel hit arama tohumlarını ekle
        val fallbackSeeds = listOf(
            localizedQuickPicksQuery(langCode, contentCountry.countryCode) to Pair(localization, contentCountry),
            localizedAlternatePopularQuery(langCode, contentCountry.countryCode) to Pair(localization, contentCountry),
            "top music hits official audio" to Pair(Localization("US", "en"), ContentCountry("US")),
            "viral music charts official video" to Pair(Localization("US", "en"), ContentCountry("US"))
        )
        if (collected.size < 12) {
            val firstSeed = fallbackSeeds.first()
            val outcome = searchFeedQueryWithPage(firstSeed.first, firstSeed.second.first, firstSeed.second.second)
            collected.addAll(filterAndRecordSeen(section, outcome.tracks))
            outcome.nextPage?.let {
                continuations.add(
                    SectionContinuation.SearchPage(
                        query = firstSeed.first,
                        contentFilters = outcome.usedFilters,
                        localization = firstSeed.second.first,
                        contentCountry = firstSeed.second.second,
                        nextPage = it,
                        requirePositiveMusicSignal = outcome.requirePositiveMusicSignal
                    )
                )
            }
            fallbackSeeds.drop(1).forEach { (q, locPair) ->
                continuations.add(SectionContinuation.QuerySeed(q, locPair.first, locPair.second))
            }
        } else {
            fallbackSeeds.forEach { (q, locPair) ->
                continuations.add(SectionContinuation.QuerySeed(q, locPair.first, locPair.second))
            }
        }

        enqueueContinuations(section, continuations)
        return collected
    }

    /**
     * Otomatik kişiselleştirilmiş "Benzer Sanatçılar" otomatik satırını arama geçmişi, favoriler ve son çalınanlara göre yükler.
     */
    private suspend fun loadInitialSimilarArtistsSection(
        searchHistoryQueries: List<String>,
        favorites: List<AuraTrackRef>,
        recentlyPlayed: List<AuraTrackRef>,
        localization: Localization,
        contentCountry: ContentCountry
    ): List<YouTubeTrackResult> = coroutineScope {
        val section = HomeFeedSectionType.SIMILAR_ARTISTS
        val continuations = mutableListOf<SectionContinuation>()
        val collected = mutableListOf<YouTubeTrackResult>()

        val allSeeds = mutableSetOf<String>()
        allSeeds.addAll(searchHistoryQueries)
        favorites.forEach {
            if (it.title.isNotBlank()) allSeeds.add(it.title)
            if (it.channelName.isNotBlank()) allSeeds.add(it.channelName)
        }
        recentlyPlayed.forEach {
            if (it.title.isNotBlank()) allSeeds.add(it.title)
            if (it.channelName.isNotBlank()) allSeeds.add(it.channelName)
        }

        val seed = allSeeds.firstOrNull { it.isNotBlank() && !hasNonMusicExclusionKeyword(it) } ?: "Tarkan"
        val plan = detectGenreAndSimilarArtists(seed)
        val artistsToFetch = if (plan != null && plan.similarArtists.isNotEmpty()) {
            plan.similarArtists.take(3)
        } else {
            listOf("Sezen Aksu", "Ajda Pekkan", "Kenan Doğulu")
        }

        val perArtistResults = artistsToFetch.map { artist ->
            async {
                artist to searchFeedQueryWithPage(artist, localization, contentCountry)
            }
        }.map { it.await() }

        val filteredPerArtist = perArtistResults.map { (_, outcome) ->
            val cleanTracks = outcome.tracks
            outcome.nextPage?.let { page ->
                continuations.add(
                    SectionContinuation.SearchPage(
                        query = artistsToFetch.first(),
                        contentFilters = outcome.usedFilters,
                        localization = localization,
                        contentCountry = contentCountry,
                        nextPage = page,
                        requirePositiveMusicSignal = outcome.requirePositiveMusicSignal
                    )
                )
            }
            cleanTracks.take(8)
        }

        val interleaved = interleaveTrackLists(filteredPerArtist)
        collected.addAll(filterAndRecordSeen(section, interleaved))

        enqueueContinuations(section, continuations)
        collected
    }

    /**
     * "Senin İçin" bölümünü favoriler, son çalınanlar ve arama geçmişinden otomatik kişiselleştirir;
     * Keşif Modu (Discovery Mode) açıkken aynı türden yeni sanatçıları dahil eder.
     */
    private suspend fun loadInitialForYouSection(
        searchHistoryQueries: List<String>,
        favorites: List<AuraTrackRef>,
        recentlyPlayed: List<AuraTrackRef>,
        discoveryMode: Boolean,
        localization: Localization,
        contentCountry: ContentCountry,
        langCode: String
    ): List<YouTubeTrackResult> = coroutineScope {
        val section = HomeFeedSectionType.FOR_YOU
        val continuations = mutableListOf<SectionContinuation>()
        val collected = mutableListOf<YouTubeTrackResult>()

        val allSeeds = mutableSetOf<String>()
        allSeeds.addAll(searchHistoryQueries)
        favorites.forEach {
            if (it.title.isNotBlank()) allSeeds.add(it.title)
            if (it.channelName.isNotBlank()) allSeeds.add(it.channelName)
        }
        recentlyPlayed.forEach {
            if (it.title.isNotBlank()) allSeeds.add(it.title)
            if (it.channelName.isNotBlank()) allSeeds.add(it.channelName)
        }

        val validSeeds = allSeeds
            .map { it.trim() }
            .filter { it.isNotBlank() && !hasNonMusicExclusionKeyword(it) }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(5)

        if (validSeeds.isNotEmpty()) {
            val primarySeed = validSeeds.first()
            val staticPlan = detectGenreAndSimilarArtists(
                seedQuery = primarySeed,
                excludedArtists = validSeeds
            )

            if (staticPlan != null && staticPlan.similarArtists.isNotEmpty()) {
                val excluded = listOfNotNull(staticPlan.matchedArtist) + validSeeds
                val artistLimit = if (discoveryMode) 5 else 3
                val initialArtists = staticPlan.similarArtists.take(artistLimit)
                val remainingArtists = staticPlan.similarArtists.drop(artistLimit)

                val perArtistResults = initialArtists.map { artist ->
                    async {
                        artist to searchFeedQueryWithPage(artist, localization, contentCountry)
                    }
                }.map { it.await() }

                val filteredPerArtist = perArtistResults.map { (_, outcome) ->
                    val cleanTracks = filterOutExcludedArtists(outcome.tracks, excluded)
                    outcome.nextPage?.let { page ->
                        continuations.add(
                            SectionContinuation.SearchPage(
                                query = primarySeed,
                                contentFilters = outcome.usedFilters,
                                localization = localization,
                                contentCountry = contentCountry,
                                nextPage = page,
                                requirePositiveMusicSignal = outcome.requirePositiveMusicSignal,
                                excludedArtists = excluded
                            )
                        )
                    }
                    cleanTracks.take(8)
                }

                val interleaved = interleaveTrackLists(filteredPerArtist)
                collected.addAll(filterAndRecordSeen(section, interleaved))

                remainingArtists.forEach { artist ->
                    continuations.add(
                        SectionContinuation.QuerySeed(
                            query = artist,
                            localization = localization,
                            contentCountry = contentCountry,
                            excludedArtists = excluded
                        )
                    )
                }
                continuations.add(
                    SectionContinuation.QuerySeed(
                        query = staticPlan.genreFallbackQuery,
                        localization = localization,
                        contentCountry = contentCountry,
                        excludedArtists = excluded
                    )
                )
            } else {
                val dynamicOutcome = discoverDynamicGenreAndSimilarArtists(
                    seedQuery = primarySeed,
                    localization = localization,
                    contentCountry = contentCountry
                )
                if (dynamicOutcome.tracks.isNotEmpty()) {
                    collected.addAll(filterAndRecordSeen(section, dynamicOutcome.tracks))
                }
                dynamicOutcome.continuationSeeds.forEach { seedQuery ->
                    continuations.add(
                        SectionContinuation.QuerySeed(
                            query = seedQuery,
                            localization = localization,
                            contentCountry = contentCountry,
                            excludedArtists = validSeeds
                        )
                    )
                }
            }
        }

        val regionalFallbacks = listOf(
            localizedForYouQuery(langCode, contentCountry.countryCode) to Pair(localization, contentCountry),
            localizedQuickPicksQuery(langCode, contentCountry.countryCode) to Pair(localization, contentCountry),
            "trending music mix playlist" to Pair(Localization("US", "en"), ContentCountry("US"))
        )
        if (collected.size < 10) {
            val firstRegional = regionalFallbacks.first()
            val outcome = searchFeedQueryWithPage(
                query = firstRegional.first,
                localization = firstRegional.second.first,
                contentCountry = firstRegional.second.second
            )
            collected.addAll(filterAndRecordSeen(section, outcome.tracks))
            outcome.nextPage?.let { page ->
                continuations.add(
                    SectionContinuation.SearchPage(
                        query = firstRegional.first,
                        contentFilters = outcome.usedFilters,
                        localization = firstRegional.second.first,
                        contentCountry = firstRegional.second.second,
                        nextPage = page,
                        requirePositiveMusicSignal = outcome.requirePositiveMusicSignal
                    )
                )
            }
            regionalFallbacks.drop(1).forEach { (q, locPair) ->
                continuations.add(SectionContinuation.QuerySeed(q, locPair.first, locPair.second))
            }
        } else {
            regionalFallbacks.forEach { (q, locPair) ->
                continuations.add(SectionContinuation.QuerySeed(q, locPair.first, locPair.second))
            }
        }

        enqueueContinuations(section, continuations)
        collected
    }

    /**
     * "Yeni Çıkanlar" bölümünü bölgesel ve küresel yeni müzik yayınlarıyla doldurur,
     * sayfalama token'ı ve ek sorguları sonsuz kaydırma kuyruğuna ekler.
     */
    private fun loadInitialNewReleasesSection(
        localization: Localization,
        contentCountry: ContentCountry,
        langCode: String
    ): List<YouTubeTrackResult> {
        val section = HomeFeedSectionType.NEW_RELEASES
        val continuations = mutableListOf<SectionContinuation>()
        val collected = mutableListOf<YouTubeTrackResult>()

        val regionalQuery = localizedNewReleasesQuery(langCode, contentCountry.countryCode)
        val primary = searchFeedQueryWithPage(regionalQuery, localization, contentCountry)
        collected.addAll(filterAndRecordSeen(section, primary.tracks))
        primary.nextPage?.let { page ->
            continuations.add(
                SectionContinuation.SearchPage(
                    query = regionalQuery,
                    contentFilters = primary.usedFilters,
                    localization = localization,
                    contentCountry = contentCountry,
                    nextPage = page,
                    requirePositiveMusicSignal = primary.requirePositiveMusicSignal
                )
            )
        }

        if (collected.size < 12) {
            val globalQuery = "new music releases official audio"
            val globalOutcome = searchFeedQueryWithPage(
                query = globalQuery,
                localization = Localization("US", "en"),
                contentCountry = ContentCountry("US")
            )
            collected.addAll(filterAndRecordSeen(section, globalOutcome.tracks))
            globalOutcome.nextPage?.let { page ->
                continuations.add(
                    SectionContinuation.SearchPage(
                        query = globalQuery,
                        contentFilters = globalOutcome.usedFilters,
                        localization = Localization("US", "en"),
                        contentCountry = ContentCountry("US"),
                        nextPage = page,
                        requirePositiveMusicSignal = globalOutcome.requirePositiveMusicSignal
                    )
                )
            }
        } else {
            continuations.add(
                SectionContinuation.QuerySeed(
                    query = "new music releases official audio",
                    localization = Localization("US", "en"),
                    contentCountry = ContentCountry("US")
                )
            )
        }

        continuations.add(
            SectionContinuation.QuerySeed(
                query = localizedAlternateNewReleasesQuery(langCode, contentCountry.countryCode),
                localization = localization,
                contentCountry = contentCountry
            )
        )
        continuations.add(
            SectionContinuation.QuerySeed(
                query = "new songs official music video",
                localization = Localization("US", "en"),
                contentCountry = ContentCountry("US")
            )
        )

        enqueueContinuations(section, continuations)
        return collected
    }

    /**
     * Verilen arama sorgusu veya sanatçı adından müzik türünü algılar ve aynı türdeki farklı sanatçıları döndürür.
     * Örneğin "Tarkan" -> "turkish_pop" -> Sezen Aksu, Ajda Pekkan, Kenan Doğulu vb.
     */
    internal fun detectGenreAndSimilarArtists(
        seedQuery: String,
        excludedArtists: List<String> = emptyList()
    ): GenreRecommendationPlan? {
        val normalizedSeed = AuraTextSearch.normalizeForSearch(seedQuery.trim())
        if (normalizedSeed.isBlank()) return null

        val normalizedExcluded = (excludedArtists + seedQuery)
            .map { AuraTextSearch.normalizeForSearch(it.trim()) }
            .filter { it.isNotBlank() }

        // 1. Önce sanatçı eşleşmesine bak (uzun sanatçı adlarına öncelik ver)
        for (genre in MUSIC_GENRES) {
            val matchedArtist = genre.artists
                .sortedByDescending { it.length }
                .firstOrNull { artist ->
                    val normArtist = AuraTextSearch.normalizeForSearch(artist)
                    normArtist.isNotBlank() && (
                        normalizedSeed == normArtist ||
                            normalizedSeed.contains(normArtist) ||
                            normArtist.contains(normalizedSeed) && normalizedSeed.length >= 4
                        )
                }
            if (matchedArtist != null) {
                val similar = genre.artists.filterNot { candidate ->
                    val normCandidate = AuraTextSearch.normalizeForSearch(candidate)
                    normCandidate == AuraTextSearch.normalizeForSearch(matchedArtist) ||
                        normalizedExcluded.any { ex -> ex == normCandidate || ex.contains(normCandidate) }
                }
                return GenreRecommendationPlan(
                    genreId = genre.id,
                    matchedArtist = matchedArtist,
                    similarArtists = similar.ifEmpty { genre.artists.filter { it != matchedArtist } },
                    genreFallbackQuery = genre.fallbackQuery
                )
            }
        }

        // 2. Doğrudan tür anahtar kelimesi eşleşmesi (ör. "turkish pop", "rock", "arabesk")
        for (genre in MUSIC_GENRES) {
            val keywordHit = genre.keywords.any { kw ->
                normalizedSeed.contains(AuraTextSearch.normalizeForSearch(kw))
            }
            if (keywordHit) {
                val similar = genre.artists.filterNot { candidate ->
                    val normCandidate = AuraTextSearch.normalizeForSearch(candidate)
                    normalizedExcluded.any { ex -> ex == normCandidate }
                }
                return GenreRecommendationPlan(
                    genreId = genre.id,
                    matchedArtist = null,
                    similarArtists = similar.ifEmpty { genre.artists },
                    genreFallbackQuery = genre.fallbackQuery
                )
            }
        }

        return null
    }

    private data class DynamicGenreResult(
        val tracks: List<YouTubeTrackResult>,
        val continuationSeeds: List<String>
    )

    /**
     * Statik sanatçı listesinde yer almayan sorgular için ilk parçanın etiket/açıklama ve YouTube ilişkili
     * videolarından tür ve benzer sanatçı çıkarımı yapar; aynı sanatçı yerine farklı sanatçıları öne çıkarır.
     */
    private fun discoverDynamicGenreAndSimilarArtists(
        seedQuery: String,
        localization: Localization,
        contentCountry: ContentCountry
    ): DynamicGenreResult {
        val initialOutcome = searchFeedQueryWithPage(seedQuery, localization, contentCountry)
        val firstTrack = initialOutcome.tracks.firstOrNull() ?: return DynamicGenreResult(emptyList(), emptyList())

        val seedArtistTokens = extractArtistTokens(seedQuery)
        val relatedFromStream = mutableListOf<YouTubeTrackResult>()
        val metadataTexts = mutableListOf(firstTrack.title, firstTrack.channelName)

        runCatching {
            val streamExtractor = ServiceList.YouTube.getStreamExtractor(firstTrack.videoWatchUrl)
            streamExtractor.forceLocalization(localization)
            streamExtractor.forceContentCountry(contentCountry)
            streamExtractor.fetchPage()
            metadataTexts.add(streamExtractor.category.orEmpty())
            metadataTexts.addAll(streamExtractor.tags)
            metadataTexts.add(streamExtractor.description?.content.orEmpty().take(400))

            val relatedMusic = streamExtractor.relatedItems?.items
                ?.filterIsInstance<StreamInfoItem>()
                ?.filter { !it.url.isNullOrBlank() && isLikelyMusicStreamItem(it, requirePositiveMusicSignal = true) }
                .orEmpty()
            relatedFromStream.addAll(mapStreamItems(relatedMusic))
        }.onFailure { err ->
            logWarn("Dinamik tür algılama uyarısı [$seedQuery]: ${err.message}")
        }

        val combinedMetadata = metadataTexts.joinToString(" ")
        val detectedPlan = detectGenreAndSimilarArtists(
            seedQuery = combinedMetadata,
            excludedArtists = listOf(seedQuery, firstTrack.channelName)
        )

        val tracks = mutableListOf<YouTubeTrackResult>()
        val continuationSeeds = mutableListOf<String>()

        // İlişkili akışlardan aranan sanatçı dışındaki sanatçıları ekle
        val otherArtistRelated = relatedFromStream.filterNot { track ->
            matchesAnyArtistToken(track, seedArtistTokens + extractArtistTokens(firstTrack.channelName))
        }
        tracks.addAll(otherArtistRelated)

        if (detectedPlan != null) {
            detectedPlan.similarArtists.take(2).forEach { similarArtist ->
                val artistOutcome = searchFeedQueryWithPage(similarArtist, localization, contentCountry)
                tracks.addAll(
                    filterOutExcludedArtists(
                        tracks = artistOutcome.tracks.take(6),
                        excludedArtists = listOf(seedQuery, firstTrack.channelName)
                    )
                )
            }
            continuationSeeds.addAll(detectedPlan.similarArtists.drop(2))
            continuationSeeds.add(detectedPlan.genreFallbackQuery)
        } else if (tracks.isNotEmpty()) {
            tracks.distinctBy { it.channelName }.take(4).forEach { track ->
                if (track.channelName.isNotBlank()) {
                    continuationSeeds.add(track.channelName)
                }
            }
        }

        return DynamicGenreResult(
            tracks = tracks.distinctBy { it.videoWatchUrl },
            continuationSeeds = continuationSeeds.distinct()
        )
    }

    private fun extractArtistTokens(raw: String): List<String> {
        val norm = AuraTextSearch.normalizeForSearch(raw)
        if (norm.isBlank()) return emptyList()
        return listOf(norm) + norm.split(" ", "-", "&", ",").filter { it.length >= 4 }
    }

    private fun matchesAnyArtistToken(track: YouTubeTrackResult, tokens: List<String>): Boolean {
        if (tokens.isEmpty()) return false
        val normTitle = AuraTextSearch.normalizeForSearch(track.title)
        val normChannel = AuraTextSearch.normalizeForSearch(track.channelName)
        return tokens.any { token ->
            token.length >= 4 && (normTitle.contains(token) || normChannel.contains(token))
        }
    }

    private fun filterOutExcludedArtists(
        tracks: List<YouTubeTrackResult>,
        excludedArtists: List<String>
    ): List<YouTubeTrackResult> {
        if (excludedArtists.isEmpty()) return tracks
        val normalizedExcluded = excludedArtists
            .map { AuraTextSearch.normalizeForSearch(it.trim()) }
            .filter { it.length >= 3 }
        if (normalizedExcluded.isEmpty()) return tracks
        val filtered = tracks.filterNot { track ->
            val normTitle = AuraTextSearch.normalizeForSearch(track.title)
            val normChannel = AuraTextSearch.normalizeForSearch(track.channelName)
            normalizedExcluded.any { artist ->
                normChannel.contains(artist) || normTitle.contains(artist)
            }
        }
        return filtered.ifEmpty { tracks }
    }

    private fun interleaveTrackLists(lists: List<List<YouTubeTrackResult>>): List<YouTubeTrackResult> {
        val merged = mutableListOf<YouTubeTrackResult>()
        val maxLen = lists.maxOfOrNull { it.size } ?: 0
        for (i in 0 until maxLen) {
            for (list in lists) {
                list.getOrNull(i)?.let { merged.add(it) }
            }
        }
        return merged.distinctBy { it.videoWatchUrl }
    }

    /**
     * Belirtilen NewPipeExtractor kiosk kimliğini ülke ve dil ayarını zorlayarak çeker,
     * yalnızca müzik içeriklerini geçirir ve varsa sonraki sayfa token'ını döndürür.
     */
    private fun fetchKioskTracks(
        kioskId: String,
        localization: Localization,
        contentCountry: ContentCountry,
        requirePositiveMusicSignal: Boolean
    ): KioskFetchOutcome {
        return runCatching {
            val kioskList = ServiceList.YouTube.kioskList
            val extractor = kioskList.getExtractorById(kioskId, null, localization)
            extractor.forceLocalization(localization)
            extractor.forceContentCountry(contentCountry)
            extractor.fetchPage()
            val page = extractor.initialPage
            val musicItems = page.items
                .filterIsInstance<StreamInfoItem>()
                .filter { !it.url.isNullOrBlank() && isLikelyMusicStreamItem(it, requirePositiveMusicSignal) }
            KioskFetchOutcome(
                tracks = mapStreamItems(musicItems).distinctBy { it.videoWatchUrl },
                nextPage = if (page.hasNextPage()) page.nextPage else null
            )
        }.onFailure { err ->
            logWarn("Bölgesel müzik kiosku alınamadı [kiosk=$kioskId, country=${contentCountry.countryCode}]: ${err.message}")
        }.getOrDefault(KioskFetchOutcome(emptyList(), null))
    }

    private fun fetchKioskPageTracks(
        kioskId: String,
        localization: Localization,
        contentCountry: ContentCountry,
        page: Page,
        requirePositiveMusicSignal: Boolean
    ): KioskFetchOutcome {
        return runCatching {
            val kioskList = ServiceList.YouTube.kioskList
            val extractor = kioskList.getExtractorById(kioskId, null, localization)
            extractor.forceLocalization(localization)
            extractor.forceContentCountry(contentCountry)
            val next = extractor.getPage(page)
            val musicItems = next.items
                .filterIsInstance<StreamInfoItem>()
                .filter { !it.url.isNullOrBlank() && isLikelyMusicStreamItem(it, requirePositiveMusicSignal) }
            KioskFetchOutcome(
                tracks = mapStreamItems(musicItems).distinctBy { it.videoWatchUrl },
                nextPage = if (next.hasNextPage()) next.nextPage else null
            )
        }.onFailure { err ->
            logWarn("Kiosk sonraki sayfa alınamadı [kiosk=$kioskId]: ${err.message}")
        }.getOrDefault(KioskFetchOutcome(emptyList(), null))
    }

    private fun localizedQuickPicksQuery(langCode: String, countryCode: String): String {
        return when {
            countryCode == "TR" || langCode == "tr" -> "türkçe popüler şarkılar top 50"
            countryCode == "DE" || langCode == "de" -> "deutsche charts musik hits"
            langCode == "ar" -> "أغاني عربية الأكثر استماعاً"
            langCode == "es" -> "éxitos musicales más escuchados"
            langCode == "ru" -> "популярная музыка хиты"
            else -> "top music hits official audio"
        }
    }

    private fun localizedAlternatePopularQuery(langCode: String, countryCode: String): String {
        return when {
            countryCode == "TR" || langCode == "tr" -> "en çok dinlenen türkçe şarkılar"
            countryCode == "DE" || langCode == "de" -> "aktuelle musik charts deutschland"
            langCode == "ar" -> "موسيقى عربية شائعة"
            langCode == "es" -> "música más popular éxitos"
            langCode == "ru" -> "лучшие русские треки"
            else -> "popular music charts official video"
        }
    }

    private fun localizedForYouQuery(langCode: String, countryCode: String): String {
        return when {
            countryCode == "TR" || langCode == "tr" -> "türkçe pop rock alternatif karışık"
            countryCode == "DE" || langCode == "de" -> "deutschpop indie rock mix"
            langCode == "ar" -> "موسيقى عربية مختارة"
            langCode == "es" -> "música latina mix recomendada"
            langCode == "ru" -> "русская музыка микс"
            else -> "trending music mix playlist"
        }
    }

    private fun localizedNewReleasesQuery(langCode: String, countryCode: String): String {
        return when {
            countryCode == "TR" || langCode == "tr" -> "yeni çıkan türkçe şarkılar resmi"
            countryCode == "DE" || langCode == "de" -> "neue musik deutschland offiziell"
            langCode == "ar" -> "أغاني عربية جديدة"
            langCode == "es" -> "nuevos lanzamientos música"
            langCode == "ru" -> "новинки русской музыки"
            else -> "new music releases official audio"
        }
    }

    private fun localizedAlternateNewReleasesQuery(langCode: String, countryCode: String): String {
        return when {
            countryCode == "TR" || langCode == "tr" -> "yeni video klip türkçe müzik"
            countryCode == "DE" || langCode == "de" -> "neuheiten musik video offiziell"
            langCode == "ar" -> "جديد الأغاني العربية فيديو كليب"
            langCode == "es" -> "estrenos musicales video oficial"
            langCode == "ru" -> "свежие клипы русская музыка"
            else -> "fresh music singles official video"
        }
    }

    /**
     * Ana Sayfa bölümleri için öncelikle YouTube Music (music_songs / music_videos) arama filtresiyle
     * müzik listesi ve sonsuz kaydırma için sonraki sayfa belirtecini döndürür.
     */
    private fun searchFeedQueryWithPage(
        query: String,
        localization: Localization = Localization("TR", "tr"),
        contentCountry: ContentCountry = ContentCountry("TR")
    ): SearchFetchOutcome {
        val cleanQuery = query.trim()
        if (cleanQuery.isEmpty()) {
            return SearchFetchOutcome(emptyList(), null, emptyList(), false)
        }

        val songsFilters = listOf(YoutubeSearchQueryHandlerFactory.MUSIC_SONGS)
        val musicSongs = executeFilteredFeedSearch(
            query = cleanQuery,
            contentFilters = songsFilters,
            localization = localization,
            contentCountry = contentCountry,
            requirePositiveMusicSignal = false
        )
        if (musicSongs.tracks.size >= 6) {
            return SearchFetchOutcome(
                tracks = musicSongs.tracks,
                nextPage = musicSongs.nextPage,
                usedFilters = songsFilters,
                requirePositiveMusicSignal = false
            )
        }

        val videosFilters = listOf(YoutubeSearchQueryHandlerFactory.MUSIC_VIDEOS)
        val musicVideos = executeFilteredFeedSearch(
            query = cleanQuery,
            contentFilters = videosFilters,
            localization = localization,
            contentCountry = contentCountry,
            requirePositiveMusicSignal = false
        )
        val combinedMusic = (musicSongs.tracks + musicVideos.tracks).distinctBy { it.videoWatchUrl }
        if (combinedMusic.size >= 4) {
            return SearchFetchOutcome(
                tracks = combinedMusic,
                nextPage = musicVideos.nextPage ?: musicSongs.nextPage,
                usedFilters = if (musicVideos.nextPage != null) videosFilters else songsFilters,
                requirePositiveMusicSignal = false
            )
        }

        // Yedek: genel arama sonuçlarını katı müzik anahtar kelimeleri ve film/dizi/fragman dışlamasıyla süz
        val generalFiltered = executeFilteredFeedSearch(
            query = cleanQuery,
            contentFilters = emptyList(),
            localization = localization,
            contentCountry = contentCountry,
            requirePositiveMusicSignal = true
        )
        return SearchFetchOutcome(
            tracks = (combinedMusic + generalFiltered.tracks).distinctBy { it.videoWatchUrl },
            nextPage = generalFiltered.nextPage,
            usedFilters = emptyList(),
            requirePositiveMusicSignal = true
        )
    }

    private fun executeFilteredFeedSearch(
        query: String,
        contentFilters: List<String>,
        localization: Localization,
        contentCountry: ContentCountry,
        requirePositiveMusicSignal: Boolean
    ): KioskFetchOutcome {
        return runCatching {
            val extractor = if (contentFilters.isNotEmpty()) {
                ServiceList.YouTube.getSearchExtractor(query, contentFilters, "")
            } else {
                ServiceList.YouTube.getSearchExtractor(query)
            }
            extractor.forceLocalization(localization)
            extractor.forceContentCountry(contentCountry)
            extractor.fetchPage()
            val page = extractor.initialPage
            val musicItems = page.items
                .filterIsInstance<StreamInfoItem>()
                .filter { !it.url.isNullOrBlank() && isLikelyMusicStreamItem(it, requirePositiveMusicSignal) }
            KioskFetchOutcome(
                tracks = mapStreamItems(musicItems).distinctBy { it.videoWatchUrl },
                nextPage = if (page.hasNextPage()) page.nextPage else null
            )
        }.onFailure { err ->
            logWarn("Ana sayfa müzik araması başarısız [$query, filters=$contentFilters]: ${err.message}")
        }.getOrDefault(KioskFetchOutcome(emptyList(), null))
    }

    private fun fetchSearchPageTracks(
        query: String,
        contentFilters: List<String>,
        localization: Localization,
        contentCountry: ContentCountry,
        page: Page,
        requirePositiveMusicSignal: Boolean
    ): KioskFetchOutcome {
        return runCatching {
            val extractor = if (contentFilters.isNotEmpty()) {
                ServiceList.YouTube.getSearchExtractor(query, contentFilters, "")
            } else {
                ServiceList.YouTube.getSearchExtractor(query)
            }
            extractor.forceLocalization(localization)
            extractor.forceContentCountry(contentCountry)
            val next = extractor.getPage(page)
            val musicItems = next.items
                .filterIsInstance<StreamInfoItem>()
                .filter { !it.url.isNullOrBlank() && isLikelyMusicStreamItem(it, requirePositiveMusicSignal) }
            KioskFetchOutcome(
                tracks = mapStreamItems(musicItems).distinctBy { it.videoWatchUrl },
                nextPage = if (next.hasNextPage()) next.nextPage else null
            )
        }.onFailure { err ->
            logWarn("Ana sayfa müzik arama devam sayfası başarısız [$query]: ${err.message}")
        }.getOrDefault(KioskFetchOutcome(emptyList(), null))
    }

    /**
     * StreamInfoItem öğesinin müzik videosu/şarkı olup olmadığını kontrol eder;
     * Shorts, canlı yayınlar, uzun filmler/diziler, fragmanlar ve komedi skeçlerini eler.
     */
    private fun isLikelyMusicStreamItem(
        item: StreamInfoItem,
        requirePositiveMusicSignal: Boolean
    ): Boolean {
        if (item.isShortFormContent) return false
        if (item.streamType != StreamType.VIDEO_STREAM && item.streamType != StreamType.AUDIO_STREAM) {
            return false
        }
        return isLikelyMusicTrack(
            title = item.name.orEmpty(),
            channelName = item.uploaderName.orEmpty(),
            durationSeconds = item.duration,
            descriptionOrCategory = item.shortDescription.orEmpty(),
            requirePositiveMusicSignal = requirePositiveMusicSignal
        )
    }

    /**
     * Başlık, kanal adı, kategori/açıklama ve süreye bakarak içeriğin yalnızca müzik olduğunu doğrular.
     * Film, dizi, fragman, TV programı, komedi skeci, podcast ve oyun videolarını eler.
     */
    internal fun isLikelyMusicTrack(
        title: String,
        channelName: String,
        durationSeconds: Long,
        descriptionOrCategory: String = "",
        requirePositiveMusicSignal: Boolean = true
    ): Boolean {
        if (durationSeconds !in 30L..900L) return false
        val combined = "$title $channelName $descriptionOrCategory"
        if (hasNonMusicExclusionKeyword(combined)) return false
        if (!requirePositiveMusicSignal) return true

        val lowerCategory = descriptionOrCategory.trim().lowercase(Locale.ROOT)
        if (lowerCategory == "music" || lowerCategory == "müzik" || lowerCategory.contains("category: music")) {
            return true
        }
        return hasPositiveMusicKeyword(title, channelName, descriptionOrCategory)
    }

    private fun hasNonMusicExclusionKeyword(text: String): Boolean {
        val lower = text.lowercase(Locale.ROOT)
        val exclusionPatterns = listOf(
            "official trailer", "teaser trailer", "movie trailer", "film trailer", "trailer", "fragman",
            "teaser", "full movie", "full film", "tv show", "tv series", "episode", "bölüm", "sezon",
            "dizi", "comedy sketch", "stand up", "stand-up", "skeç", "komedi", "güldür güldür",
            "podcast", "interview", "röportaj", "documentary", "belgesel", "gameplay", "walkthrough",
            "let's play", "unboxing", "reaction", "tepki", "maç özeti", "highlights", "haber", "news",
            "فيلم", "مسلسل", "حلقة", "إعلان", "تريلر", "كوميديا", "بودكاست", "مقابلة",
            "película", "tráiler", "episodio", "capítulo", "serie", "comedia",
            "фильм", "трейлер", "сериал", "серия", "выпуск", "подкаст", "интервью", "комедия"
        )
        return exclusionPatterns.any { kw -> lower.contains(kw) }
    }

    private fun hasPositiveMusicKeyword(
        title: String,
        channelName: String,
        description: String
    ): Boolean {
        val lowerTitle = title.lowercase(Locale.ROOT)
        val lowerChannel = channelName.lowercase(Locale.ROOT)
        val lowerCombined = "$lowerTitle $lowerChannel ${description.lowercase(Locale.ROOT)}"

        // Sanatçı - Şarkı başlık deseni (" - " içeren ve dışlama kelimesi barındırmayan müzik başlıkları)
        val hasArtistSongSeparator = title.contains(" - ") && title.length in 6..120
        if (hasArtistSongSeparator) return true

        val channelMusicSignals = listOf(
            "vevo", " - topic", "topic", "music", "müzik", "records", "record", "entertainment",
            "netd", "audio", "sound", "recordings", "prod", "official", "orchestra", "band", "quartet"
        )
        if (channelMusicSignals.any { lowerChannel.contains(it) }) return true

        val titleAndDescSignals = listOf(
            "official video", "official music video", "official audio", "music video", "lyric video",
            "lyrics", "audio", "music", "song", "single", "album", "remix", "cover", "live",
            "acoustic", "unplugged", "concert", "feat.", "ft.", "prod.", "remastered", "mv",
            "şarkı", "müzik", "resmi klip", "video klip", "klip", "akustik", "canlı performans", "konser",
            "أغنية", "كليب", "موسيقى", "طرب", "عزف", "كلمات",
            "canción", "música", "letra", "en vivo", "video oficial",
            "песня", "музыка", "клип", "аудио", "премьера трека", "ремикс"
        )
        return titleAndDescSignals.any { lowerCombined.contains(it) }
    }

    /**
     * InfoItem listesini yalnızca geçerli video/ses sonuçlarına (StreamInfoItem) dönüştürür.
     */
    private fun mapStreamItems(items: List<org.schabi.newpipe.extractor.InfoItem>): List<YouTubeTrackResult> {
        return items.filterIsInstance<StreamInfoItem>()
            .filter { !it.url.isNullOrBlank() }
            .map { item ->
                val thumb = item.thumbnails.maxByOrNull { it.width }?.url
                    ?: item.thumbnails.lastOrNull()?.url
                    ?: ""
                YouTubeTrackResult(
                    id = item.url.hashCode().toString(),
                    title = item.name.orEmpty(),
                    channelName = item.uploaderName.orEmpty(),
                    durationSeconds = item.duration,
                    thumbnailUrl = thumb,
                    videoWatchUrl = item.url
                )
            }
    }

    /**
     * Video URL'sinden doğrudan progresif ses akışını çözer:
     * - PROXY_FALLBACK ("Piped / Invidious" veya "Farklı Sunucudan Dene"): Yalnızca Piped ve Invidious dener.
     * - AUTO ("Otomatik"): Önce VISIONOS (istemci 101, visitorData ile, PO Token olmadan) dener;
     *   erişilemezse veya HTTP 403 dönerse TVHTML5/IOS/ANDROID_VR ile vakit kaybetmeden DOĞRUDAN Piped/Invidious'a geçer.
     * - DIRECT_YOUTUBE ("Doğrudan YouTube"): Yalnızca doğrudan YouTube istemcilerini dener.
     */
    suspend fun extractDirectAudioStream(
        videoWatchUrl: String,
        targetBitrateKbps: Int = 192,
        fastMode: Boolean = true,
        serverMode: DownloadServerMode = DownloadServerMode.AUTO,
        onProxyFallback: ((String) -> Unit)? = null
    ): DirectAudioStream = withContext(Dispatchers.IO) {
        ensureInitialized()
        if (serverMode != DownloadServerMode.PROXY_FALLBACK) {
            getCachedAudioStream(videoWatchUrl)?.let { cached ->
                if (serverMode != DownloadServerMode.DIRECT_YOUTUBE || !cached.isProxyStream) {
                    if (cached.isProxyStream) {
                        onProxyFallback?.invoke("Piped")
                    }
                    logInfo("5 dakikalık bellek önbelleğinden ses akışı kullanılıyor: ${cached.url.take(100)}")
                    return@withContext cached
                }
            }
        } else {
            invalidateCachedStreams(videoWatchUrl)
        }

        var lastError: Throwable? = null
        val videoId = extractYouTubeVideoId(videoWatchUrl)
            ?: throw IllegalStateException("Geçersiz YouTube video bağlantısı: $videoWatchUrl")

        // "Farklı Sunucudan Dene" veya PROXY_FALLBACK modu seçiliyse ZORLA yalnızca Piped/Invidious dene
        if (serverMode == DownloadServerMode.PROXY_FALLBACK) {
            try {
                logInfo("Piped/Invidious zorunlu yedek ses araması başlatılıyor ($videoId)")
                onProxyFallback?.invoke("Piped")
                val fallbackStream = extractAudioViaFallbacks(videoId, targetBitrateKbps)
                _lastStreamExtractionError.value = null
                cacheAudioStream(videoWatchUrl, fallbackStream)
                return@withContext fallbackStream
            } catch (t: Throwable) {
                lastError = t
                val finalErrorSummary = buildErrorDiagnosticSummary(lastError)
                _lastStreamExtractionError.value = finalErrorSummary
                logWarn("Piped/Invidious zorunlu ses araması başarısız [$videoId]: $finalErrorSummary")
                throw IllegalStateException(IP_BLOCKED_TURKISH_MESSAGE, lastError)
            }
        }

        // Gerçek visitorData değerini watch HTML veya visitor_id üzerinden al (PO Token kullanılmaz)
        val visitorData = fetchVisitorData(videoId)

        // 1. Önce VISIONOS (istemci 101) dene ve gerçek indirme erişilebilirliğini (403 kontrolü) doğrula
        try {
            logInfo("Sessiz istemci deneniyor: ${InnertubeClient.VISIONOS.clientName} ($videoId)")
            val (audioStreams, _) = fetchInnertubeStreams(videoId, InnertubeClient.VISIONOS, visitorData)
            val chosen = selectBestAudioCandidate(audioStreams, targetBitrateKbps)
            if (chosen != null && isValidDirectMediaUrl(chosen.url) &&
                isDirectStreamReachable(chosen.url, InnertubeClient.VISIONOS.clientName)
            ) {
                _lastStreamExtractionError.value = null
                logInfo("VISIONOS ses akışı başarılı ve erişilebilir: ${chosen.url.take(100)}")
                cacheAudioStream(videoWatchUrl, chosen)
                return@withContext chosen
            } else if (chosen != null) {
                logWarn("VISIONOS ses akışı HTTP 403/erişim engeli verdi [$videoId], Piped/Invidious'a geçiliyor.")
            }
        } catch (t: Throwable) {
            lastError = t
            logWarn("VISIONOS uyarısı [$videoId]: ${t.message}")
        }

        // 2. AUTO ("Otomatik") modda VISIONOS başarısızsa TVHTML5/IOS/ANDROID_VR denemeden DOĞRUDAN Piped/Invidious'a geç
        if (serverMode == DownloadServerMode.AUTO) {
            try {
                logInfo("VISIONOS başarısız/engelli; doğrudan Piped/Invidious sunucularına geçiliyor ($videoId)")
                onProxyFallback?.invoke("Piped")
                val fallbackStream = extractAudioViaFallbacks(videoId, targetBitrateKbps)
                _lastStreamExtractionError.value = null
                cacheAudioStream(videoWatchUrl, fallbackStream)
                return@withContext fallbackStream
            } catch (t: Throwable) {
                lastError = t
                logWarn("Piped/Invidious ses yedeği başarısız [$videoId]: ${t.message}")
            }

            // Vekiller de başarısız olursa NewPipeExtractor'ın doğrudan ses akışını son çare olarak dene
            try {
                val extractor = ServiceList.YouTube.getStreamExtractor(videoWatchUrl)
                extractor.fetchPage()
                val progressiveStreams = extractor.audioStreams
                    .filter { stream -> isValidProgressiveDirectStream(stream) }
                if (progressiveStreams.isNotEmpty()) {
                    val m4aStreams = progressiveStreams.filter {
                        it.format?.suffix.equals("m4a", ignoreCase = true)
                    }
                    val candidates = m4aStreams.ifEmpty { progressiveStreams }
                    val selected = candidates.minByOrNull { stream ->
                        abs(stream.averageBitrate - targetBitrateKbps)
                    } ?: candidates.maxByOrNull { it.averageBitrate }!!
                    val ext = selected.format?.suffix?.lowercase() ?: "m4a"
                    val mime = selected.format?.mimeType ?: if (ext == "m4a") "audio/mp4" else "audio/webm"
                    val streamUrl = selected.content.orEmpty()
                    if (streamUrl.isNotBlank() && isDirectStreamReachable(streamUrl, "NewPipeAuto")) {
                        _lastStreamExtractionError.value = null
                        val result = DirectAudioStream(
                            url = streamUrl,
                            averageBitrateKbps = selected.averageBitrate,
                            fileExtension = ext,
                            mimeType = mime
                        )
                        cacheAudioStream(videoWatchUrl, result)
                        return@withContext result
                    }
                }
            } catch (t: Throwable) {
                lastError = t
                logWarn("NewPipeExtractor AUTO ses akışı uyarısı [$videoWatchUrl]: ${t.message}")
            }
        }

        // 3. Yalnızca DIRECT_YOUTUBE modunda diğer doğrudan YouTube istemcilerini dene
        if (serverMode == DownloadServerMode.DIRECT_YOUTUBE) {
            val directClients = listOf(
                InnertubeClient.TVHTML5_SIMPLY_EMBEDDED,
                InnertubeClient.IOS,
                InnertubeClient.ANDROID_VR,
                InnertubeClient.ANDROID_TESTSUITE
            )
            for (client in directClients) {
                try {
                    logInfo("Doğrudan YouTube yedeği deneniyor: ${client.clientName} ($videoId)")
                    val (audioStreams, _) = fetchInnertubeStreams(videoId, client, visitorData)
                    val chosen = selectBestAudioCandidate(audioStreams, targetBitrateKbps)
                    if (chosen != null && isValidDirectMediaUrl(chosen.url) &&
                        isDirectStreamReachable(chosen.url, client.clientName)
                    ) {
                        _lastStreamExtractionError.value = null
                        cacheAudioStream(videoWatchUrl, chosen)
                        return@withContext chosen
                    }
                } catch (t: Throwable) {
                    lastError = t
                    logWarn("${client.clientName} uyarısı [$videoId]: ${t.message}")
                }
            }

            try {
                val extractor = ServiceList.YouTube.getStreamExtractor(videoWatchUrl)
                extractor.fetchPage()

                val progressiveStreams = extractor.audioStreams
                    .filter { stream -> isValidProgressiveDirectStream(stream) }

                if (progressiveStreams.isNotEmpty()) {
                    val m4aStreams = progressiveStreams.filter {
                        it.format?.suffix.equals("m4a", ignoreCase = true)
                    }
                    val candidates = m4aStreams.ifEmpty { progressiveStreams }
                    val selected = candidates.minByOrNull { stream ->
                        abs(stream.averageBitrate - targetBitrateKbps)
                    } ?: candidates.maxByOrNull { it.averageBitrate }!!

                    val ext = selected.format?.suffix?.lowercase() ?: "m4a"
                    val mime = selected.format?.mimeType ?: if (ext == "m4a") "audio/mp4" else "audio/webm"
                    val streamUrl = selected.content.orEmpty()
                    if (streamUrl.isNotBlank() && isDirectStreamReachable(streamUrl, "NewPipe")) {
                        _lastStreamExtractionError.value = null
                        val result = DirectAudioStream(
                            url = streamUrl,
                            averageBitrateKbps = selected.averageBitrate,
                            fileExtension = ext,
                            mimeType = mime
                        )
                        cacheAudioStream(videoWatchUrl, result)
                        return@withContext result
                    }
                }
            } catch (t: Throwable) {
                lastError = t
                logWarn("NewPipeExtractor ses akışı uyarısı [$videoWatchUrl]: ${t.message}")
            }

            if (context != null) {
                try {
                    val (audioStreams, _) = extractStreamsViaWebView(context, videoId)
                    val chosen = selectBestAudioCandidate(audioStreams, targetBitrateKbps)
                    if (chosen != null && isValidDirectMediaUrl(chosen.url) &&
                        isDirectStreamReachable(chosen.url, "WebView")
                    ) {
                        _lastStreamExtractionError.value = null
                        cacheAudioStream(videoWatchUrl, chosen)
                        return@withContext chosen
                    }
                } catch (t: Throwable) {
                    lastError = t
                    logWarn("WebView ses yedeği uyarısı [$videoId]: ${t.message}")
                }
            }
        }

        val finalErrorSummary = buildErrorDiagnosticSummary(lastError)
        _lastStreamExtractionError.value = finalErrorSummary
        logWarn("Tüm ses akışı yöntemleri tükendi [$videoId]. Son durum: $finalErrorSummary")
        throw IllegalStateException(IP_BLOCKED_TURKISH_MESSAGE, lastError)
    }

    /**
     * Video için mevcut olan doğrudan progresif MP4 çözünürlüklerini çözer:
     * - PROXY_FALLBACK: Yalnızca Piped/Invidious dener.
     * - AUTO: Önce VISIONOS (101) dener; başarısız/403 ise TVHTML5/IOS/ANDROID_VR denemeden DOĞRUDAN Piped/Invidious'a geçer.
     * - DIRECT_YOUTUBE: Yalnızca doğrudan YouTube istemcilerini dener.
     */
    suspend fun extractAvailableVideoStreams(
        videoWatchUrl: String,
        fastMode: Boolean = true,
        serverMode: DownloadServerMode = DownloadServerMode.AUTO,
        onProxyFallback: ((String) -> Unit)? = null
    ): List<VideoResolutionOption> = withContext(Dispatchers.IO) {
        ensureInitialized()
        if (serverMode != DownloadServerMode.PROXY_FALLBACK) {
            getCachedVideoStream(videoWatchUrl)?.let { cached ->
                val isCachedProxy = cached.firstOrNull()?.isProxyStream == true
                if (serverMode != DownloadServerMode.DIRECT_YOUTUBE || !isCachedProxy) {
                    if (isCachedProxy) {
                        onProxyFallback?.invoke("Piped")
                    }
                    logInfo("5 dakikalık bellek önbelleğinden video akışları kullanılıyor: ${cached.size} seçenek")
                    return@withContext cached
                }
            }
        } else {
            invalidateCachedStreams(videoWatchUrl)
        }

        var lastError: Throwable? = null
        val videoId = extractYouTubeVideoId(videoWatchUrl)
            ?: throw IllegalStateException("Geçersiz YouTube video bağlantısı: $videoWatchUrl")

        // Zorunlu Piped/Invidious modu
        if (serverMode == DownloadServerMode.PROXY_FALLBACK) {
            logInfo("Piped/Invidious zorunlu yedek video araması başlatılıyor ($videoId)")
            onProxyFallback?.invoke("Piped")
            val fallbackVideos = extractVideoViaFallbacks(videoId)
            if (fallbackVideos.isNotEmpty()) {
                _lastStreamExtractionError.value = null
                cacheVideoStream(videoWatchUrl, fallbackVideos)
                return@withContext fallbackVideos
            }
            _lastStreamExtractionError.value = IP_BLOCKED_TURKISH_MESSAGE
            throw IllegalStateException(IP_BLOCKED_TURKISH_MESSAGE)
        }

        val visitorData = fetchVisitorData(videoId)

        // 1. Önce VISIONOS (istemci 101) dene ve gerçek erişilebilirliğini doğrula
        try {
            logInfo("Video için istemci deneniyor: ${InnertubeClient.VISIONOS.clientName} ($videoId)")
            val (_, videoStreams) = fetchInnertubeStreams(videoId, InnertubeClient.VISIONOS, visitorData)
            if (videoStreams.isNotEmpty() &&
                isDirectStreamReachable(videoStreams.first().url, "VISIONOS_Video")
            ) {
                _lastStreamExtractionError.value = null
                logInfo("VISIONOS video başarılı ve erişilebilir (${videoStreams.size} seçenek)")
                cacheVideoStream(videoWatchUrl, videoStreams)
                return@withContext videoStreams
            } else if (videoStreams.isNotEmpty()) {
                logWarn("VISIONOS video akışı HTTP 403/erişim engeli verdi [$videoId], Piped/Invidious'a geçiliyor.")
            }
        } catch (t: Throwable) {
            lastError = t
            logWarn("VISIONOS video uyarısı [$videoId]: ${t.message}")
        }

        // 2. AUTO modda VISIONOS başarısızsa TVHTML5/IOS/ANDROID_VR denemeden DOĞRUDAN Piped/Invidious'a geç
        if (serverMode == DownloadServerMode.AUTO) {
            logInfo("VISIONOS video başarısız/engelli; doğrudan Piped/Invidious sunucularına geçiliyor ($videoId)")
            onProxyFallback?.invoke("Piped")
            val fallbackVideos = extractVideoViaFallbacks(videoId)
            if (fallbackVideos.isNotEmpty()) {
                _lastStreamExtractionError.value = null
                cacheVideoStream(videoWatchUrl, fallbackVideos)
                return@withContext fallbackVideos
            }
        }

        // 3. Yalnızca DIRECT_YOUTUBE modunda diğer YouTube istemcilerini dene
        if (serverMode == DownloadServerMode.DIRECT_YOUTUBE) {
            val directClients = listOf(
                InnertubeClient.TVHTML5_SIMPLY_EMBEDDED,
                InnertubeClient.IOS,
                InnertubeClient.ANDROID_VR,
                InnertubeClient.ANDROID_TESTSUITE
            )
            for (client in directClients) {
                try {
                    logInfo("Doğrudan video yedeği deneniyor: ${client.clientName} ($videoId)")
                    val (_, videoStreams) = fetchInnertubeStreams(videoId, client, visitorData)
                    if (videoStreams.isNotEmpty() &&
                        isDirectStreamReachable(videoStreams.first().url, "${client.clientName}_Video")
                    ) {
                        _lastStreamExtractionError.value = null
                        cacheVideoStream(videoWatchUrl, videoStreams)
                        return@withContext videoStreams
                    }
                } catch (t: Throwable) {
                    lastError = t
                    logWarn("${client.clientName} video uyarısı [$videoId]: ${t.message}")
                }
            }

            try {
                val extractor = ServiceList.YouTube.getStreamExtractor(videoWatchUrl)
                extractor.fetchPage()

                val mapped = extractor.videoStreams
                    .filter { stream -> isValidProgressiveDirectVideo(stream) }
                    .mapNotNull { stream ->
                        val res = stream.getResolution().orEmpty().trim()
                        val url = stream.content.orEmpty()
                        if (res.isBlank() || url.isBlank()) return@mapNotNull null
                        val ext = stream.format?.suffix?.lowercase() ?: "mp4"
                        val mime = stream.format?.mimeType ?: "video/mp4"
                        VideoResolutionOption(
                            resolutionLabel = res,
                            heightPx = parseResolutionHeight(res),
                            url = url,
                            fileExtension = ext,
                            mimeType = mime
                        )
                    }
                    .distinctBy { it.resolutionLabel }
                    .sortedByDescending { it.heightPx }

                if (mapped.isNotEmpty() && isDirectStreamReachable(mapped.first().url, "NewPipe_Video")) {
                    _lastStreamExtractionError.value = null
                    cacheVideoStream(videoWatchUrl, mapped)
                    return@withContext mapped
                }
            } catch (t: Throwable) {
                lastError = t
                logWarn("NewPipeExtractor video akışı uyarısı [$videoWatchUrl]: ${t.message}")
            }

            if (context != null) {
                try {
                    val (_, videoStreams) = extractStreamsViaWebView(context, videoId)
                    if (videoStreams.isNotEmpty() && isDirectStreamReachable(videoStreams.first().url, "WebView_Video")) {
                        _lastStreamExtractionError.value = null
                        cacheVideoStream(videoWatchUrl, videoStreams)
                        return@withContext videoStreams
                    }
                } catch (t: Throwable) {
                    lastError = t
                    logWarn("Video WebView son çare uyarısı [$videoId]: ${t.message}")
                }
            }
        }

        val finalErrorSummary = buildErrorDiagnosticSummary(lastError)
        _lastStreamExtractionError.value = finalErrorSummary
        logWarn("Tüm video akışı yöntemleri tükendi [$videoId]. Son durum: $finalErrorSummary")
        throw IllegalStateException(IP_BLOCKED_TURKISH_MESSAGE, lastError)
    }

    internal enum class InnertubeClient(
        val clientName: String,
        val clientVersion: String,
        val clientIdHeader: String,
        val userAgent: String
    ) {
        VISIONOS(
            clientName = "VISIONOS",
            clientVersion = "0.1",
            clientIdHeader = "101",
            userAgent = "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 (KHTML, like Gecko) Version/17.0 Safari/605.1.15"
        ),
        TVHTML5_SIMPLY_EMBEDDED(
            clientName = "TVHTML5_SIMPLY_EMBEDDED_PLAYER",
            clientVersion = "2.0",
            clientIdHeader = "85",
            userAgent = "Mozilla/5.0 (ChromiumStylePlatform) Cobalt/Version"
        ),
        ANDROID_VR(
            clientName = "ANDROID_VR",
            clientVersion = "1.60.19",
            clientIdHeader = "28",
            userAgent = "com.google.android.apps.youtube.vr.oculus/1.60.19 (Linux; U; Android 12L; eureka-user Build/SQ3A.220605.009.A1) gzip"
        ),
        IOS(
            clientName = "IOS",
            clientVersion = "20.10.4",
            clientIdHeader = "5",
            userAgent = "com.google.ios.youtube/20.10.4 (iPhone16,2; U; CPU iOS 18_3_2 like Mac OS X;)"
        ),
        WEB_EMBEDDED(
            clientName = "WEB_EMBEDDED_PLAYER",
            clientVersion = "1.20250310.01.00",
            clientIdHeader = "56",
            userAgent = AuraHttpClientProvider.USER_AGENT
        ),
        ANDROID_TESTSUITE(
            clientName = "ANDROID_TESTSUITE",
            clientVersion = "1.9",
            clientIdHeader = "30",
            userAgent = "Mozilla/5.0 (Linux; Android 12; Pixel 6) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Mobile Safari/537.36"
        )
    }

    /**
     * YouTube izleme sayfasından veya Innertube visitor_id ucundan gerçek visitorData değerini getirir.
     * PO Token olmadan VISIONOS istemcisi için gereklidir ve 5 dakika önbellekte tutulur.
     */
    internal fun fetchVisitorData(videoId: String): String? {
        val now = System.currentTimeMillis()
        visitorDataCache["global"]?.let { (cached, ts) ->
            if (now - ts < CACHE_TTL_MS && cached.isNotBlank()) return cached
        }

        // 1. Watch sayfası HTML içinden visitorData değerini çıkar
        val fromHtml = runCatching {
            val req = Request.Builder()
                .url("https://www.youtube.com/watch?v=$videoId&hl=tr")
                .get()
                .header("User-Agent", AuraHttpClientProvider.USER_AGENT)
                .header("Accept-Language", "tr-TR,tr;q=0.9,en-US;q=0.8")
                .build()
            AuraHttpClientProvider.fastProxyProbeClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val html = resp.body?.string().orEmpty()
                extractVisitorDataFromText(html)
            }
        }.getOrNull()

        if (!fromHtml.isNullOrBlank()) {
            visitorDataCache["global"] = fromHtml to now
            logDebug("Watch sayfasından visitorData alındı: ${fromHtml.take(24)}...")
            return fromHtml
        }

        // 2. Yedek: /youtubei/v1/visitor_id ucundan visitorData al
        val fromApi = runCatching {
            val payload = buildJsonObject {
                put("context", buildJsonObject {
                    put("client", buildJsonObject {
                        put("clientName", "WEB")
                        put("clientVersion", "2.20250310.01.00")
                        put("hl", "tr")
                        put("gl", "TR")
                    })
                })
            }
            val req = Request.Builder()
                .url("https://www.youtube.com/youtubei/v1/visitor_id?prettyPrint=false")
                .post(payload.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
                .header("User-Agent", AuraHttpClientProvider.USER_AGENT)
                .header("Origin", "https://www.youtube.com")
                .build()
            AuraHttpClientProvider.fastProxyProbeClient.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) return@use null
                val body = resp.body?.string().orEmpty()
                val root = jsonParser.parseToJsonElement(body).jsonObject
                root["responseContext"]?.asObjectOrNull()?.optString("visitorData")
                    ?.takeIf { it.isNotBlank() }
            }
        }.getOrNull()

        if (!fromApi.isNullOrBlank()) {
            visitorDataCache["global"] = fromApi to now
            logDebug("visitor_id ucundan visitorData alındı: ${fromApi.take(24)}...")
        }
        return fromApi
    }

    /**
     * HTML veya JSON metninden "visitorData" / "VISITOR_DATA" değerini ayıklar.
     */
    internal fun extractVisitorDataFromText(text: String): String? {
        val regex = Regex("""["'](?:visitorData|VISITOR_DATA)["']\s*:\s*["']([^"']+)["']""")
        return regex.find(text)?.groupValues?.getOrNull(1)?.takeIf { it.isNotBlank() }
    }

    /**
     * Belirtilen YouTube Innertube istemcisiyle /youtubei/v1/player üzerinden doğrudan akışları çeker.
     * PO Token kesinlikle gönderilmez; mevcutsa gerçek visitorData eklenir.
     */
    internal fun fetchInnertubeStreams(
        videoId: String,
        client: InnertubeClient,
        visitorData: String? = null
    ): Pair<List<DirectAudioStream>, List<VideoResolutionOption>> {
        val bodyJson = buildInnertubeRequestBody(videoId, client, visitorData)
        val reqBuilder = Request.Builder()
            .url("https://www.youtube.com/youtubei/v1/player?prettyPrint=false")
            .post(bodyJson.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .header("User-Agent", client.userAgent)
            .header("Referer", AuraHttpClientProvider.YOUTUBE_REFERER)
            .header("Origin", "https://www.youtube.com")
            .header("X-YouTube-Client-Name", client.clientIdHeader)
            .header("X-YouTube-Client-Version", client.clientVersion)
            .header("Content-Type", "application/json")

        if (!visitorData.isNullOrBlank()) {
            reqBuilder.header("X-Goog-Visitor-Id", visitorData)
        }

        val req = reqBuilder.build()
        logDebug("Innertube Retry Headers [${client.clientName}]: ${req.headers}")

        AuraHttpClientProvider.fastProxyProbeClient.newCall(req).execute().use { resp ->
            val rawBody = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                logWarn(
                    "Innertube [${client.clientName}] HTTP ${resp.code} yanıtı: ${rawBody.take(500)}"
                )
                throw IllegalStateException("Innertube HTTP ${resp.code}: ${resp.message}")
            }
            return parsePlayerResponseStreams(rawBody, client.clientName)
        }
    }

    /**
     * Innertube /youtubei/v1/player isteği için istemciye uygun JSON gövdesini oluşturur (PO Token içermez).
     */
    internal fun buildInnertubeRequestBody(
        videoId: String,
        client: InnertubeClient,
        visitorData: String? = null
    ): JsonObject {
        val clientJson = buildJsonObject {
            put("clientName", client.clientName)
            put("clientVersion", client.clientVersion)
            put("hl", "tr")
            put("gl", "TR")
            if (!visitorData.isNullOrBlank()) {
                put("visitorData", visitorData)
            }
            when (client) {
                InnertubeClient.VISIONOS -> {
                    put("deviceMake", "Apple")
                    put("deviceModel", "RealityDevice14,1")
                    put("osName", "visionOS")
                    put("osVersion", "1.0")
                    put("platform", "DESKTOP")
                }
                InnertubeClient.TVHTML5_SIMPLY_EMBEDDED -> {
                    put("clientScreen", "EMBED")
                }
                InnertubeClient.ANDROID_VR -> {
                    put("deviceMake", "Oculus")
                    put("deviceModel", "Quest 3")
                    put("osName", "Android")
                    put("osVersion", "12L")
                    put("androidSdkVersion", 32)
                }
                InnertubeClient.IOS -> {
                    put("deviceMake", "Apple")
                    put("deviceModel", "iPhone16,2")
                    put("osName", "iPhone")
                    put("osVersion", "18.3.2.22D82")
                }
                InnertubeClient.ANDROID_TESTSUITE -> {
                    put("androidSdkVersion", 30)
                    put("osName", "Android")
                    put("osVersion", "12")
                    put("utcOffsetMinutes", 0)
                }
                InnertubeClient.WEB_EMBEDDED -> Unit
            }
        }
        val contextJson = buildJsonObject {
            put("client", clientJson)
            if (client == InnertubeClient.WEB_EMBEDDED || client == InnertubeClient.TVHTML5_SIMPLY_EMBEDDED) {
                put("thirdParty", buildJsonObject { put("embedUrl", "https://www.youtube.com/") })
            }
        }
        return buildJsonObject {
            put("context", contextJson)
            put("videoId", videoId)
            put("contentCheckOk", true)
            put("racyOk", true)
        }
    }

    /**
     * YouTube player JSON yanıtından (Innertube veya ytInitialPlayerResponse) ses ve video akışlarını ayrıştırır.
     */
    internal fun parsePlayerResponseStreams(
        rawJson: String,
        sourceLabel: String
    ): Pair<List<DirectAudioStream>, List<VideoResolutionOption>> {
        val json = jsonParser.parseToJsonElement(rawJson).jsonObject
        val playability = json["playabilityStatus"].asObjectOrNull()
        val status = playability.optString("status")
        if (status != "OK") {
            val reason = playability.optString("reason")
            logWarn("$sourceLabel playability yanıtı [$status]: $reason")
            throw IllegalStateException("Playability $status: $reason")
        }

        val streamingData = json["streamingData"].asObjectOrNull()
            ?: throw IllegalStateException("$sourceLabel streamingData boş döndü")

        val audioList = mutableListOf<DirectAudioStream>()
        val adaptiveArr = streamingData["adaptiveFormats"].asArrayOrEmpty()
        for (elem in adaptiveArr) {
            val fmt = elem.asObjectOrNull() ?: continue
            val mimeFull = fmt.optString("mimeType", "")
            if (!mimeFull.startsWith("audio/", ignoreCase = true)) continue
            val url = fmt.optString("url").trim()
            if (!isValidDirectMediaUrl(url)) continue
            val mime = mimeFull.substringBefore(";").trim()
            val bitrate = fmt.optInt("bitrate", 128000) / 1000
            val ext = if (mime.contains("mp4")) "m4a" else "webm"
            audioList.add(
                DirectAudioStream(
                    url = url,
                    averageBitrateKbps = bitrate,
                    fileExtension = ext,
                    mimeType = mime
                )
            )
        }

        val videoList = mutableListOf<VideoResolutionOption>()
        val formatsArr = streamingData["formats"].asArrayOrEmpty()
        for (elem in formatsArr) {
            val fmt = elem.asObjectOrNull() ?: continue
            val url = fmt.optString("url").trim()
            if (!isValidDirectMediaUrl(url)) continue
            val mimeFull = fmt.optString("mimeType", "video/mp4")
            val mime = mimeFull.substringBefore(";").trim()
            val label = fmt.optString("qualityLabel", "").trim()
            val height = fmt.optInt("height", parseResolutionHeight(label))
            val resolvedLabel = label.ifBlank { if (height > 0) "${height}p" else "" }
            if (resolvedLabel.isBlank()) continue
            val ext = if (mime.contains("webm")) "webm" else "mp4"
            videoList.add(
                VideoResolutionOption(
                    resolutionLabel = resolvedLabel,
                    heightPx = height,
                    url = url,
                    fileExtension = ext,
                    mimeType = mime
                )
            )
        }

        return audioList to videoList.distinctBy { it.resolutionLabel }.sortedByDescending { it.heightPx }
    }

    /**
     * Son çare olarak önce hafif OkHttp ile watch sayfasından ytInitialPlayerResponse verisini çıkarır;
     * gerekirse WebView'u güvenli yazılım katmanı, onRenderProcessGone koruması ve ertelenmiş destroy() ile kullanır.
     */
    @SuppressLint("SetJavaScriptEnabled")
    private suspend fun extractStreamsViaWebView(
        appContext: Context,
        videoId: String
    ): Pair<List<DirectAudioStream>, List<VideoResolutionOption>> {
        // 1) Önce WebView/Chromium sürecini başlatmadan doğrudan HTTP watch HTML'inden çıkarım dene
        val httpPlayerJson = runCatching {
            extractWatchPagePlayerJsonViaHttp(videoId)
        }.getOrNull()

        if (!httpPlayerJson.isNullOrBlank()) {
            // Playability hatası (örn. LOGIN_REQUIRED) varsa doğrudan fırlat; WebView açmaya gerek yok
            val parsedFromHttp = parsePlayerResponseStreams(httpPlayerJson, "WatchPageHTTP")
            if (parsedFromHttp.first.isNotEmpty() || parsedFromHttp.second.isNotEmpty()) {
                return parsedFromHttp
            }
        }

        // 2) Yalnızca HTTP HTML'den akış çıkarılamadıysa güvenli WebView fallback'ini çalıştır
        val rawPlayerJson = withTimeoutOrNull(9_000L) {
            withContext(Dispatchers.Main) {
                suspendCancellableCoroutine { cont ->
                    val mainHandler = Handler(Looper.getMainLooper())
                    val webView = WebView(appContext)
                    var completed = false
                    var pendingRetryRunnable: Runnable? = null

                    fun scheduleDestroy() {
                        pendingRetryRunnable?.let { mainHandler.removeCallbacks(it) }
                        pendingRetryRunnable = null
                        mainHandler.post {
                            runCatching {
                                webView.stopLoading()
                                webView.onPause()
                                webView.webViewClient = WebViewClient()
                                webView.clearHistory()
                                webView.removeAllViews()
                                webView.destroy()
                            }
                        }
                    }

                    fun finish(result: String?) {
                        if (!completed) {
                            completed = true
                            scheduleDestroy()
                            if (cont.isActive) cont.resume(result)
                        }
                    }

                    cont.invokeOnCancellation {
                        completed = true
                        scheduleDestroy()
                    }

                    // Başsız (unattached) WebView'de GPU yüzey/bellek çökmesini önlemek için yazılım katmanı kullan
                    webView.setLayerType(View.LAYER_TYPE_SOFTWARE, null)
                    webView.settings.apply {
                        javaScriptEnabled = true
                        domStorageEnabled = true
                        databaseEnabled = false
                        loadsImagesAutomatically = false
                        blockNetworkImage = true
                        mediaPlaybackRequiresUserGesture = true
                        cacheMode = WebSettings.LOAD_NO_CACHE
                        userAgentString = AuraHttpClientProvider.USER_AGENT
                    }

                    webView.webViewClient = object : WebViewClient() {
                        private var retriedOnce = false

                        private fun evaluatePlayerResponse(view: WebView?) {
                            if (completed || view == null) return
                            val script = """
                                (function() {
                                    try {
                                        if (window.ytInitialPlayerResponse) {
                                            return JSON.stringify(window.ytInitialPlayerResponse);
                                        }
                                        return '';
                                    } catch(e) {
                                        return '';
                                    }
                                })();
                            """.trimIndent()
                            runCatching {
                                view.evaluateJavascript(script) { value ->
                                    if (completed) return@evaluateJavascript
                                    val cleaned = decodeEvaluateJavascriptResult(value)
                                    if (cleaned.isNotBlank() && cleaned != "null") {
                                        finish(cleaned)
                                    } else if (!retriedOnce) {
                                        retriedOnce = true
                                        val retry = Runnable { evaluatePlayerResponse(view) }
                                        pendingRetryRunnable = retry
                                        mainHandler.postDelayed(retry, 600L)
                                    } else {
                                        finish(null)
                                    }
                                }
                            }.onFailure {
                                finish(null)
                            }
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (!completed && url != "about:blank") {
                                evaluatePlayerResponse(view)
                            }
                        }

                        override fun onRenderProcessGone(
                            view: WebView?,
                            detail: RenderProcessGoneDetail?
                        ): Boolean {
                            val crashed = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                                detail?.didCrash() ?: true
                            } else {
                                true
                            }
                            Log.w(TAG, "WebView renderer kapandı (didCrash=$crashed); uygulama korunuyor.")
                            finish(null)
                            return true
                        }

                        override fun onReceivedError(
                            view: WebView?,
                            request: WebResourceRequest?,
                            error: WebResourceError?
                        ) {
                            if (request?.isForMainFrame == true) {
                                val desc = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                                    "${error?.errorCode}: ${error?.description}"
                                } else {
                                    "WebView main-frame error"
                                }
                                Log.e(TAG, "WebView ana sayfa yükleme hatası [$desc] (${request.url})")
                                finish(null)
                            }
                        }

                        @Deprecated("Deprecated in API 23")
                        override fun onReceivedError(
                            view: WebView?,
                            errorCode: Int,
                            description: String?,
                            failingUrl: String?
                        ) {
                            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
                                Log.e(TAG, "WebView yükleme hatası [$errorCode]: $description ($failingUrl)")
                                finish(null)
                            }
                        }
                    }

                    webView.loadUrl("https://m.youtube.com/watch?v=$videoId")
                }
            }
        }

        if (rawPlayerJson.isNullOrBlank()) {
            throw IllegalStateException("WebView ytInitialPlayerResponse çıkarılamadı.")
        }
        return parsePlayerResponseStreams(rawPlayerJson, "WebView")
    }

    /**
     * OkHttp ile YouTube watch sayfası HTML'ini indirip ytInitialPlayerResponse JSON nesnesini ayıklar.
     */
    internal fun extractWatchPagePlayerJsonViaHttp(videoId: String): String? {
        val req = Request.Builder()
            .url("https://www.youtube.com/watch?v=$videoId&hl=tr&bpctr=9999999999&has_verified=1")
            .get()
            .header("User-Agent", AuraHttpClientProvider.USER_AGENT)
            .header("Accept-Language", "tr-TR,tr;q=0.9,en-US;q=0.8,en;q=0.7")
            .header("Referer", AuraHttpClientProvider.YOUTUBE_REFERER)
            .build()

        AuraHttpClientProvider.fallbackApiClient.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) return null
            val html = resp.body?.string().orEmpty()
            return extractBalancedPlayerJsonFromHtml(html)
        }
    }

    /**
     * HTML içindeki "ytInitialPlayerResponse = {...}" JSON nesnesini dengeli parantez sayımıyla çıkarır.
     */
    internal fun extractBalancedPlayerJsonFromHtml(html: String): String? {
        val marker = "ytInitialPlayerResponse"
        var searchFrom = 0
        while (searchFrom < html.length) {
            val idx = html.indexOf(marker, startIndex = searchFrom)
            if (idx < 0) return null
            val eqIdx = html.indexOf('=', idx + marker.length)
            if (eqIdx < 0) return null
            var i = eqIdx + 1
            while (i < html.length && html[i].isWhitespace()) i++
            if (i < html.length && html[i] == '{') {
                var depth = 0
                var inString = false
                var escaped = false
                val start = i
                while (i < html.length) {
                    val ch = html[i]
                    if (inString) {
                        if (escaped) {
                            escaped = false
                        } else if (ch == '\\') {
                            escaped = true
                        } else if (ch == '"') {
                            inString = false
                        }
                    } else {
                        when (ch) {
                            '"' -> inString = true
                            '{' -> depth++
                            '}' -> {
                                depth--
                                if (depth == 0) {
                                    return html.substring(start, i + 1)
                                }
                            }
                        }
                    }
                    i++
                }
                return null
            }
            searchFrom = idx + marker.length
        }
        return null
    }

    /**
     * WebView.evaluateJavascript sonucundaki JSON string tırnak ve kaçış karakterlerini çözer.
     */
    private fun decodeEvaluateJavascriptResult(raw: String?): String {
        if (raw.isNullOrBlank() || raw == "null") return ""
        return runCatching {
            val element = jsonParser.parseToJsonElement(raw)
            (element as? JsonPrimitive)?.contentOrNull.orEmpty()
        }.getOrDefault("")
    }

    /**
     * Piped ve Invidious yedek API örnekleri üzerinden doğrudan progresif ses akışı çözer ve erişilebilirliğini doğrular.
     * YouTube googlevideo URL'leri IP engeline takılabildiği için önce proxy barındıran akış URL'lerini dener.
     */
    private fun extractAudioViaFallbacks(
        videoId: String,
        targetBitrateKbps: Int
    ): DirectAudioStream {
        for (instance in discoverPipedInstances()) {
            val streams = fetchPipedAudioStreams(instance, videoId)
            val ordered = orderAudioCandidates(streams, targetBitrateKbps).take(3)
            for (candidate in ordered) {
                if (isDirectStreamReachable(candidate.url, "Piped:$instance")) {
                    logInfo("Piped yedeği başarılı ($instance): ${candidate.url.take(100)}")
                    return candidate
                }
            }
        }

        for (instance in discoverInvidiousInstances()) {
            val streams = fetchInvidiousAudioStreams(instance, videoId)
            val ordered = orderAudioCandidates(streams, targetBitrateKbps).take(3)
            for (candidate in ordered) {
                if (isDirectStreamReachable(candidate.url, "Invidious:$instance")) {
                    logInfo("Invidious yedeği başarılı ($instance): ${candidate.url.take(100)}")
                    return candidate
                }
            }
        }

        throw IllegalStateException("Piped ve Invidious yedek sunucularından geçerli ses akışı alınamadı.")
    }

    /**
     * Piped ve Invidious yedek API örnekleri üzerinden doğrudan progresif video akışlarını çözer.
     */
    private fun extractVideoViaFallbacks(videoId: String): List<VideoResolutionOption> {
        for (instance in discoverPipedInstances()) {
            val videos = fetchPipedVideoStreams(instance, videoId)
            val probeCandidates = videos.sortedBy { if (it.url.contains("googlevideo.com")) 1 else 0 }.take(2)
            if (probeCandidates.any { isDirectStreamReachable(it.url, "PipedVideo:$instance") }) {
                logInfo("Piped video yedeği başarılı ($instance): ${videos.size} çözünürlük")
                return videos
            }
        }

        for (instance in discoverInvidiousInstances()) {
            val videos = fetchInvidiousVideoStreams(instance, videoId)
            val probeCandidates = videos.sortedBy { if (it.url.contains("googlevideo.com")) 1 else 0 }.take(2)
            if (probeCandidates.any { isDirectStreamReachable(it.url, "InvidiousVideo:$instance") }) {
                logInfo("Invidious video yedeği başarılı ($instance): ${videos.size} çözünürlük")
                return videos
            }
        }

        return emptyList()
    }

    /**
     * Güncel Piped örnek listesini getirir (5 dakika önbellekli).
     */
    private fun discoverPipedInstances(): List<String> {
        val now = System.currentTimeMillis()
        pipedInstancesCache["list"]?.let { (cached, ts) ->
            if (now - ts < CACHE_TTL_MS && cached.isNotEmpty()) return cached
        }

        val dynamic = runCatching {
            val url = "https://piped-instances.kavin.rocks/"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", AuraHttpClientProvider.USER_AGENT)
                .build()
            AuraHttpClientProvider.fastProxyProbeClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    logWarn("Piped örnek listesi uyarısı [$url] HTTP ${resp.code}: ${body.take(400)}")
                    return@use emptyList()
                }
                val arr = jsonParser.parseToJsonElement(body).jsonArray
                buildList {
                    for (elem in arr) {
                        val obj = elem.asObjectOrNull() ?: continue
                        val apiUrl = obj.optString("api_url").trim().trimEnd('/')
                        val up = obj.optBoolean("up_to_date", true)
                        if (apiUrl.startsWith("https://") && up) add(apiUrl)
                    }
                }
            }
        }.onFailure { err ->
            logWarn("Piped örnek listesi alınamadı: ${err.message}")
        }.getOrDefault(emptyList())

        val combined = (PIPED_INSTANCES + dynamic).distinct().take(8)
        pipedInstancesCache["list"] = combined to now
        return combined
    }

    /**
     * Güncel sağlıklı Invidious örnek listesini getirir (5 dakika önbellekli).
     */
    private fun discoverInvidiousInstances(): List<String> {
        val now = System.currentTimeMillis()
        invidiousInstancesCache["list"]?.let { (cached, ts) ->
            if (now - ts < CACHE_TTL_MS && cached.isNotEmpty()) return cached
        }

        val dynamic = runCatching {
            val url = "https://api.invidious.io/instances.json?sort_by=health"
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", AuraHttpClientProvider.USER_AGENT)
                .build()
            AuraHttpClientProvider.fastProxyProbeClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    logWarn("Invidious örnek listesi uyarısı [$url] HTTP ${resp.code}: ${body.take(400)}")
                    return@use emptyList()
                }
                val arr = jsonParser.parseToJsonElement(body).jsonArray
                buildList {
                    for (elem in arr) {
                        val pair = elem as? JsonArray ?: continue
                        val info = pair.getOrNull(1).asObjectOrNull() ?: continue
                        val type = info.optString("type")
                        val apiEnabled = info.optBoolean("api", false)
                        val uri = info.optString("uri").trim().trimEnd('/')
                        if (type == "https" && apiEnabled && uri.startsWith("https://")) {
                            add(uri)
                        }
                    }
                }
            }
        }.onFailure { err ->
            logWarn("Invidious örnek listesi alınamadı: ${err.message}")
        }.getOrDefault(emptyList())

        val combined = (INVIDIOUS_INSTANCES + dynamic).distinct().take(8)
        invidiousInstancesCache["list"] = combined to now
        return combined
    }

    /**
     * Piped /streams/{videoId} uç noktasından ses akışlarını ayrıştırır; hata durumunda HTTP durum ve gövdesini loglar.
     */
    private fun fetchPipedAudioStreams(instanceBase: String, videoId: String): List<DirectAudioStream> {
        val url = "$instanceBase/streams/$videoId"
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", AuraHttpClientProvider.USER_AGENT)
                .build()
            AuraHttpClientProvider.fastProxyProbeClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    logWarn("Piped ses uyarısı [$url] HTTP ${resp.code}: ${body.take(500)}")
                    return@use emptyList()
                }
                val json = jsonParser.parseToJsonElement(body).jsonObject
                if (json.containsKey("error")) {
                    logWarn("Piped JSON uyarısı [$url]: ${json.optString("error")} - ${json.optString("message")}")
                    return@use emptyList()
                }
                val arr = json["audioStreams"].asArrayOrEmpty()
                buildList {
                    for (elem in arr) {
                        val item = elem.asObjectOrNull() ?: continue
                        val rawUrl = item.optString("url").trim()
                        val streamUrl = if (rawUrl.startsWith("/")) "$instanceBase$rawUrl" else rawUrl
                        if (!isValidDirectMediaUrl(streamUrl)) continue
                        val rawBitrate = item.optInt("bitrate", 128000)
                        val kbps = if (rawBitrate > 1000) rawBitrate / 1000 else rawBitrate
                        val mime = item.optString("mimeType", "audio/mp4").substringBefore(";").trim()
                        val formatStr = item.optString("format", "").lowercase()
                        val ext = when {
                            formatStr.contains("m4a") || mime.contains("mp4") -> "m4a"
                            formatStr.contains("webm") || mime.contains("webm") -> "webm"
                            else -> "m4a"
                        }
                        add(
                            DirectAudioStream(
                                url = streamUrl,
                                averageBitrateKbps = kbps,
                                fileExtension = ext,
                                mimeType = mime.ifBlank { "audio/mp4" },
                                isProxyStream = true
                            )
                        )
                    }
                }
            }
        }.onFailure { err ->
            logWarn("Piped ses istisnası [$url]: ${err.message}")
        }.getOrDefault(emptyList())
    }

    /**
     * Piped /streams/{videoId} uç noktasından video+ses progresif akışlarını ayrıştırır; hataları loglar.
     */
    private fun fetchPipedVideoStreams(instanceBase: String, videoId: String): List<VideoResolutionOption> {
        val url = "$instanceBase/streams/$videoId"
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", AuraHttpClientProvider.USER_AGENT)
                .build()
            AuraHttpClientProvider.fastProxyProbeClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    logWarn("Piped video uyarısı [$url] HTTP ${resp.code}: ${body.take(500)}")
                    return@use emptyList()
                }
                val json = jsonParser.parseToJsonElement(body).jsonObject
                if (json.containsKey("error")) {
                    logWarn("Piped video JSON uyarısı [$url]: ${json.optString("error")} - ${json.optString("message")}")
                    return@use emptyList()
                }
                val arr = json["videoStreams"].asArrayOrEmpty()
                buildList {
                    for (elem in arr) {
                        val item = elem.asObjectOrNull() ?: continue
                        if (item.optBoolean("videoOnly", true)) continue
                        val rawUrl = item.optString("url").trim()
                        val streamUrl = if (rawUrl.startsWith("/")) "$instanceBase$rawUrl" else rawUrl
                        if (!isValidDirectMediaUrl(streamUrl)) continue
                        val quality = item.optString("quality", "").trim()
                        if (quality.isBlank()) continue
                        val height = item.optInt("height", parseResolutionHeight(quality))
                        val mime = item.optString("mimeType", "video/mp4").substringBefore(";").trim()
                        val ext = if (mime.contains("webm")) "webm" else "mp4"
                        add(
                            VideoResolutionOption(
                                resolutionLabel = quality,
                                heightPx = height,
                                url = streamUrl,
                                fileExtension = ext,
                                mimeType = mime.ifBlank { "video/mp4" },
                                isProxyStream = true
                            )
                        )
                    }
                }.distinctBy { it.resolutionLabel }.sortedByDescending { it.heightPx }
            }
        }.onFailure { err ->
            logWarn("Piped video istisnası [$url]: ${err.message}")
        }.getOrDefault(emptyList())
    }

    /**
     * Invidious /api/v1/videos/{videoId}?local=true uç noktasından ses akışlarını ayrıştırır; hataları loglar.
     */
    private fun fetchInvidiousAudioStreams(instanceBase: String, videoId: String): List<DirectAudioStream> {
        val url = "$instanceBase/api/v1/videos/$videoId?local=true"
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", AuraHttpClientProvider.USER_AGENT)
                .build()
            AuraHttpClientProvider.fastProxyProbeClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    logWarn("Invidious ses uyarısı [$url] HTTP ${resp.code}: ${body.take(500)}")
                    return@use emptyList()
                }
                val json = jsonParser.parseToJsonElement(body).jsonObject
                if (json.containsKey("error")) {
                    logWarn("Invidious JSON uyarısı [$url]: ${json.optString("error")}")
                    return@use emptyList()
                }
                val arr = json["adaptiveFormats"].asArrayOrEmpty()
                buildList {
                    for (elem in arr) {
                        val item = elem.asObjectOrNull() ?: continue
                        val type = item.optString("type", "")
                        if (!type.startsWith("audio/", ignoreCase = true)) continue
                        val rawUrl = item.optString("url").trim()
                        val itag = item.optString("itag").trim()
                        val resolvedUrl = resolveInvidiousMediaUrl(instanceBase, videoId, rawUrl, itag)
                        if (!isValidDirectMediaUrl(resolvedUrl)) continue

                        val rawBitrate = item.optString("bitrate", "128000").toIntOrNull()
                            ?: item.optInt("bitrate", 128000)
                        val kbps = if (rawBitrate > 1000) rawBitrate / 1000 else rawBitrate
                        val mime = type.substringBefore(";").trim()
                        val ext = if (mime.contains("mp4")) "m4a" else "webm"
                        add(
                            DirectAudioStream(
                                url = resolvedUrl,
                                averageBitrateKbps = kbps,
                                fileExtension = ext,
                                mimeType = mime,
                                isProxyStream = true
                            )
                        )
                    }
                }
            }
        }.onFailure { err ->
            logWarn("Invidious ses istisnası [$url]: ${err.message}")
        }.getOrDefault(emptyList())
    }

    /**
     * Invidious /api/v1/videos/{videoId}?local=true uç noktasından muxed MP4 video akışlarını ayrıştırır; hataları loglar.
     */
    private fun fetchInvidiousVideoStreams(instanceBase: String, videoId: String): List<VideoResolutionOption> {
        val url = "$instanceBase/api/v1/videos/$videoId?local=true"
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("User-Agent", AuraHttpClientProvider.USER_AGENT)
                .build()
            AuraHttpClientProvider.fastProxyProbeClient.newCall(req).execute().use { resp ->
                val body = resp.body?.string().orEmpty()
                if (!resp.isSuccessful) {
                    logWarn("Invidious video uyarısı [$url] HTTP ${resp.code}: ${body.take(500)}")
                    return@use emptyList()
                }
                val json = jsonParser.parseToJsonElement(body).jsonObject
                if (json.containsKey("error")) {
                    logWarn("Invidious video JSON uyarısı [$url]: ${json.optString("error")}")
                    return@use emptyList()
                }
                val arr = json["formatStreams"].asArrayOrEmpty()
                buildList {
                    for (elem in arr) {
                        val item = elem.asObjectOrNull() ?: continue
                        val rawUrl = item.optString("url").trim()
                        val itag = item.optString("itag").trim()
                        val resolvedUrl = resolveInvidiousMediaUrl(instanceBase, videoId, rawUrl, itag)
                        if (!isValidDirectMediaUrl(resolvedUrl)) continue

                        val label = item.optString("qualityLabel", "").trim()
                            .ifBlank { item.optString("resolution", "").trim() }
                        if (label.isBlank()) continue
                        val mime = item.optString("type", "video/mp4").substringBefore(";").trim()
                        val ext = item.optString("container", "mp4").lowercase()
                        add(
                            VideoResolutionOption(
                                resolutionLabel = label,
                                heightPx = parseResolutionHeight(label),
                                url = resolvedUrl,
                                fileExtension = ext.ifBlank { "mp4" },
                                mimeType = mime.ifBlank { "video/mp4" },
                                isProxyStream = true
                            )
                        )
                    }
                }.distinctBy { it.resolutionLabel }.sortedByDescending { it.heightPx }
            }
        }.onFailure { err ->
            logWarn("Invidious video istisnası [$url]: ${err.message}")
        }.getOrDefault(emptyList())
    }

    /**
     * Invidious göreceli veya googlevideo URL'lerini IP uyumlu Invidious proxy URL'sine dönüştürür.
     */
    private fun resolveInvidiousMediaUrl(
        instanceBase: String,
        videoId: String,
        rawUrl: String,
        itag: String
    ): String {
        if (rawUrl.startsWith("/")) {
            return "$instanceBase$rawUrl"
        }
        if (rawUrl.contains("googlevideo.com") && itag.isNotBlank()) {
            return "$instanceBase/latest_version?id=$videoId&itag=$itag&local=true"
        }
        return rawUrl
    }

    /**
     * Aday ses akışlarını önceliklendirir:
     * 1) Doğrudan googlevideo.com yerine Piped/Invidious proxy URL'leri
     * 2) M4A kapsayıcısı ve hedef bit hızına en yakın kalite
     */
    private fun orderAudioCandidates(
        streams: List<DirectAudioStream>,
        targetBitrateKbps: Int
    ): List<DirectAudioStream> {
        return streams.sortedWith(
            compareBy<DirectAudioStream>(
                { if (it.url.contains("googlevideo.com", ignoreCase = true)) 1 else 0 },
                { if (it.fileExtension.equals("m4a", ignoreCase = true)) 0 else 1 },
                { if (it.averageBitrateKbps >= targetBitrateKbps) 0 else 1 },
                {
                    if (it.averageBitrateKbps >= targetBitrateKbps) {
                        it.averageBitrateKbps - targetBitrateKbps
                    } else {
                        -it.averageBitrateKbps
                    }
                }
            )
        )
    }

    /**
     * Aday ses akışları arasından M4A ve hedef bit hızına en yakın olanı seçer;
     * hedef bit hızına ulaşan akış yoksa mevcut en yüksek kaliteli akışı otomatik seçer.
     */
    private fun selectBestAudioCandidate(
        streams: List<DirectAudioStream>,
        targetBitrateKbps: Int
    ): DirectAudioStream? {
        if (streams.isEmpty()) return null
        val m4a = streams.filter { it.fileExtension.equals("m4a", ignoreCase = true) }
        val pool = m4a.ifEmpty { streams }
        val meetingTarget = pool.filter { it.averageBitrateKbps >= targetBitrateKbps }
        return if (meetingTarget.isNotEmpty()) {
            meetingTarget.minByOrNull { it.averageBitrateKbps - targetBitrateKbps }
        } else {
            pool.maxByOrNull { it.averageBitrateKbps }
        }
    }

    /**
     * Seçilen akış URL'sinin gerçek medya baytları döndürdüğünü doğrular; hata durumunda HTTP kod ve gövdesini loglar.
     */
    private fun isDirectStreamReachable(url: String, sourceTag: String): Boolean {
        return runCatching {
            val req = Request.Builder()
                .url(url)
                .header("Range", "bytes=0-1023")
                .build()
            AuraHttpClientProvider.fastProxyProbeClient.newCall(req).execute().use { resp ->
                if (resp.isSuccessful || resp.code == 206) {
                    true
                } else {
                    val errSnippet = resp.body?.string()?.take(300).orEmpty()
                    logWarn(
                        "Akış erişilebilir değil [$sourceTag] HTTP ${resp.code}: $errSnippet (${url.take(100)})"
                    )
                    false
                }
            }
        }.onFailure { err ->
            logWarn("Akış erişim kontrolü istisnası [$sourceTag]: ${err.message}")
        }.getOrDefault(false)
    }


    /**
     * Bir ses akışının watch sayfası URL'si olmadığını ve doğrudan progresif HTTP akışı olduğunu doğrular.
     */
    private fun isValidProgressiveDirectStream(stream: AudioStream): Boolean {
        if (!stream.isUrl) return false
        if (stream.deliveryMethod != DeliveryMethod.PROGRESSIVE_HTTP) return false
        val url = stream.content ?: return false
        return isValidDirectMediaUrl(url)
    }

    /**
     * Bir video akışının watch sayfası URL'si olmadığını ve doğrudan progresif HTTP akışı olduğunu doğrular.
     */
    private fun isValidProgressiveDirectVideo(stream: VideoStream): Boolean {
        if (!stream.isUrl) return false
        if (stream.deliveryMethod != DeliveryMethod.PROGRESSIVE_HTTP) return false
        val url = stream.content ?: return false
        return isValidDirectMediaUrl(url)
    }

    /**
     * URL'nin geçerli bir HTTP/HTTPS doğrudan medya bağlantısı olduğunu ve watch sayfası olmadığını denetler.
     */
    private fun isValidDirectMediaUrl(url: String): Boolean {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return false
        return !isWatchPageUrl(url)
    }

    /**
     * URL'nin bir YouTube izleme sayfasına işaret edip etmediğini denetler.
     */
    private fun isWatchPageUrl(url: String): Boolean {
        val lower = url.lowercase()
        return lower.contains("youtube.com/watch") ||
            lower.contains("m.youtube.com/watch") ||
            lower.contains("youtu.be/")
    }

    /**
     * Çözünürlük metninden (ör. "720p") sayısal piksel yüksekliğini ayrıştırır.
     */
    private fun parseResolutionHeight(resolution: String): Int {
        val digits = resolution.takeWhile { it.isDigit() }
        return digits.toIntOrNull() ?: 0
    }

    /**
     * Ayarlar Debug Info bölümü için son akış çözümleme hatasından okunabilir özet metin üretir.
     */
    private fun buildErrorDiagnosticSummary(lastError: Throwable?): String {
        if (lastError == null) return IP_BLOCKED_TURKISH_MESSAGE
        val type = lastError.javaClass.simpleName
        val detail = lastError.message?.take(220).orEmpty()
        return if (detail.isNotBlank()) "$type: $detail" else type
    }

    private fun JsonElement?.asObjectOrNull(): JsonObject? = this as? JsonObject

    private fun JsonElement?.asArrayOrEmpty(): JsonArray = (this as? JsonArray) ?: JsonArray(emptyList())

    private fun JsonObject?.optString(key: String, default: String = ""): String {
        val primitive = this?.get(key) as? JsonPrimitive ?: return default
        return primitive.contentOrNull ?: default
    }

    private fun JsonObject?.optInt(key: String, default: Int = 0): Int {
        val primitive = this?.get(key) as? JsonPrimitive ?: return default
        return primitive.intOrNull ?: primitive.contentOrNull?.toIntOrNull() ?: default
    }

    private fun JsonObject?.optBoolean(key: String, default: Boolean = false): Boolean {
        val primitive = this?.get(key) as? JsonPrimitive ?: return default
        return primitive.booleanOrNull ?: default
    }
}
