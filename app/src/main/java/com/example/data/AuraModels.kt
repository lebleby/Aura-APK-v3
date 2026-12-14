package com.example.data

import android.net.Uri
import kotlinx.serialization.Serializable
import org.schabi.newpipe.extractor.Page
import java.util.Locale

/**
 * MP3 dönüştürme ve akış seçimi için desteklenen bit hızları.
 */
enum class Mp3Quality(val kbps: Int) {
    Q128(128),
    Q192(192),
    Q320(320);

    companion object {
        /**
         * Verilen kbps değerine karşılık gelen Mp3Quality enum değerini döndürür.
         */
        fun fromKbps(kbps: Int): Mp3Quality = entries.firstOrNull { it.kbps == kbps } ?: Q192
    }
}

/**
 * Kütüphane oynatıcısında kullanılacak URI şeması seçeneği.
 */
enum class UriSchemeMode {
    CONTENT,
    FILE
}

/**
 * Akış çözümlemede kullanılacak sunucu önceliği.
 */
enum class DownloadServerMode {
    AUTO,
    DIRECT_YOUTUBE,
    PROXY_FALLBACK
}

/**
 * İndirilen medyanın türünü belirtir.
 */
enum class MediaType {
    AUDIO,
    VIDEO
}

/**
 * Kütüphane ekranındaki üst filtre sekmelerini temsil eder.
 */
enum class LibraryFilterTab {
    ALL,
    FAVORITES,
    PLAYLISTS
}

/**
 * Kütüphane ve Favoriler sekmeleri için kalıcı sıralama seçenekleri.
 */
enum class LibrarySortOption {
    NAME_ASC,
    NAME_DESC,
    DATE_NEWEST,
    DATE_OLDEST,
    DURATION_SHORT,
    DURATION_LONG
}

/**
 * Uygulama genelinde desteklenen 7 görsel tema seçeneği (varsayılan: AURORA).
 */
enum class AuraThemeType {
    AURORA,
    DARK,
    LIGHT,
    EMERALD,
    TURQUOISE,
    NIGHT_ELEGANCE,
    LUXURY_GOLD
}

/**
 * Türkçe karakterleri normalleştirerek büyük/küçük harf duyarsız arama ve sıralama yardımcıları sağlar.
 */
object AuraTextSearch {
    /**
     * Türkçe özel karakterleri (ı, İ, ş, ğ, ü, ö, ç) ASCII karşılıklarına indirgeyerek küçük harfe çevirir.
     */
    fun normalizeForSearch(input: String): String {
        if (input.isEmpty()) return ""
        val sb = StringBuilder(input.length)
        for (ch in input) {
            when (ch) {
                'ı', 'İ', 'I' -> sb.append('i')
                'ş', 'Ş' -> sb.append('s')
                'ğ', 'Ğ' -> sb.append('g')
                'ü', 'Ü' -> sb.append('u')
                'ö', 'Ö' -> sb.append('o')
                'ç', 'Ç' -> sb.append('c')
                else -> sb.append(ch.lowercaseChar())
            }
        }
        return sb.toString()
    }

    /**
     * Metnin sorguyu Türkçe karakter duyarsız biçimde içerip içermediğini kontrol eder.
     */
    fun matches(text: String, query: String): Boolean {
        val cleanQuery = normalizeForSearch(query.trim())
        if (cleanQuery.isEmpty()) return true
        val normalizedText = normalizeForSearch(text)
        if (normalizedText.contains(cleanQuery)) return true
        val tokens = cleanQuery.split(' ').filter { it.isNotEmpty() }
        return tokens.size > 1 && tokens.all { normalizedText.contains(it) }
    }

    /**
     * İki metni Türkçe karşılaştırma sırasına uygun biçimde kıyaslar.
     */
    fun compareNormalized(a: String, b: String): Int {
        return normalizeForSearch(a).compareTo(normalizeForSearch(b))
    }
}

/**
 * Arama geçmişi listesini yöneten saf yardımcı işlevler (en fazla 20 kayıt, en yeni üstte).
 */
object SearchHistoryHelper {
    const val MAX_HISTORY_SIZE = 20

    /**
     * Yeni sorguyu geçmişin en başına ekler, yinelenen kaydı kaldırır ve 20 kayıtla sınırlar.
     */
    fun addQuery(current: List<String>, rawQuery: String): List<String> {
        val clean = rawQuery.trim()
        if (clean.isEmpty()) return current
        val filtered = current.filterNot { it.equals(clean, ignoreCase = true) }
        return (listOf(clean) + filtered).take(MAX_HISTORY_SIZE)
    }

    /**
     * Belirtilen sorguyu geçmişten çıkarır.
     */
    fun removeQuery(current: List<String>, targetQuery: String): List<String> {
        return current.filterNot { it == targetQuery }
    }

    /**
     * Ağ önerileri başarısız olduğunda yerel geçmiş içinde Türkçe uyumlu filtreleme yapar.
     */
    fun filterSuggestions(history: List<String>, query: String): List<String> {
        val clean = query.trim()
        if (clean.isEmpty()) return history
        return history.filter { AuraTextSearch.matches(it, clean) }.take(8)
    }
}

/**
 * Kütüphane medya öğelerini ve favori parçaları arama + sıralama ölçütüne göre filtreler ve sıralar.
 */
object LibrarySorter {
    /**
     * İndirilen medya listesini başlık sorgusuna göre filtreler ve seçilen ölçüte göre sıralar.
     */
    fun filterAndSortItems(
        items: List<DownloadedMediaItem>,
        query: String,
        sortOption: LibrarySortOption,
        localChannelLabel: String = "Aura"
    ): List<DownloadedMediaItem> {
        val filtered = if (query.isBlank()) {
            items
        } else {
            items.filter { item ->
                AuraTextSearch.matches(item.displayName, query) ||
                    AuraTextSearch.matches(localChannelLabel, query)
            }
        }
        return when (sortOption) {
            LibrarySortOption.NAME_ASC -> filtered.sortedWith { a, b ->
                AuraTextSearch.compareNormalized(a.displayName, b.displayName)
            }
            LibrarySortOption.NAME_DESC -> filtered.sortedWith { a, b ->
                AuraTextSearch.compareNormalized(b.displayName, a.displayName)
            }
            LibrarySortOption.DATE_NEWEST -> filtered.sortedByDescending { it.lastModifiedMs }
            LibrarySortOption.DATE_OLDEST -> filtered.sortedBy { it.lastModifiedMs }
            LibrarySortOption.DURATION_SHORT -> filtered.sortedBy { it.durationMs }
            LibrarySortOption.DURATION_LONG -> filtered.sortedByDescending { it.durationMs }
        }
    }

    /**
     * Favori parça listesini başlık/kanal sorgusuna göre filtreler ve seçilen ölçüte göre sıralar.
     */
    fun filterAndSortFavorites(
        favorites: List<AuraTrackRef>,
        query: String,
        sortOption: LibrarySortOption
    ): List<AuraTrackRef> {
        val filtered = if (query.isBlank()) {
            favorites
        } else {
            favorites.filter { track ->
                AuraTextSearch.matches(track.title, query) ||
                    AuraTextSearch.matches(track.channelName, query)
            }
        }
        return when (sortOption) {
            LibrarySortOption.NAME_ASC -> filtered.sortedWith { a, b ->
                AuraTextSearch.compareNormalized(a.title, b.title)
            }
            LibrarySortOption.NAME_DESC -> filtered.sortedWith { a, b ->
                AuraTextSearch.compareNormalized(b.title, a.title)
            }
            LibrarySortOption.DATE_NEWEST -> filtered
            LibrarySortOption.DATE_OLDEST -> filtered.reversed()
            LibrarySortOption.DURATION_SHORT -> filtered.sortedBy { it.durationMs }
            LibrarySortOption.DURATION_LONG -> filtered.sortedByDescending { it.durationMs }
        }
    }
}

/**
 * YouTube arama sonuçlarındaki her bir medya öğesini temsil eder.
 */
data class YouTubeTrackResult(
    val id: String,
    val title: String,
    val channelName: String,
    val durationSeconds: Long,
    val thumbnailUrl: String,
    val videoWatchUrl: String
)

/**
 * Arama sayfası ve bir sonraki sayfa belirtecini taşır.
 */
data class SearchPageResult(
    val items: List<YouTubeTrackResult>,
    val nextPage: Page?
)

/**
 * Ana Sayfa öneri akışındaki üç yatay bölüm türünü tanımlar.
 */
enum class HomeFeedSectionType {
    QUICK_PICKS,
    FOR_YOU,
    NEW_RELEASES,
    SIMILAR_ARTISTS
}

/**
 * Ana Sayfa bölümlerinden tek bir sayfa için sonsuz kaydırma sonucunu taşır.
 */
data class HomeSectionPageResult(
    val tracks: List<YouTubeTrackResult> = emptyList(),
    val hasMore: Boolean = false
)

/**
 * Ana Sayfa öneri akışındaki bölümleri (Hızlı Seçimler, Senin İçin, Yeni Çıkanlar, Benzer Sanatçılar) taşır.
 */
data class HomeFeedResult(
    val quickPicks: List<YouTubeTrackResult> = emptyList(),
    val forYou: List<YouTubeTrackResult> = emptyList(),
    val newReleases: List<YouTubeTrackResult> = emptyList(),
    val similarArtists: List<YouTubeTrackResult> = emptyList(),
    val quickPicksCanLoadMore: Boolean = true,
    val forYouCanLoadMore: Boolean = true,
    val newReleasesCanLoadMore: Boolean = true,
    val similarArtistsCanLoadMore: Boolean = true
)

/**
 * Doğrudan indirilebilir veya önizlenebilir ses akışı bilgisini tutar.
 */
data class DirectAudioStream(
    val url: String,
    val averageBitrateKbps: Int,
    val fileExtension: String,
    val mimeType: String,
    val isProxyStream: Boolean = false
)

/**
 * İndirilebilir progresif video akışı seçeneğini temsil eder.
 */
data class VideoResolutionOption(
    val resolutionLabel: String,
    val heightPx: Int,
    val url: String,
    val fileExtension: String,
    val mimeType: String,
    val isProxyStream: Boolean = false
)

/**
 * Aktif indirme ve MP3 dönüştürme işleminin durumunu modeller.
 */
sealed class DownloadProgressState {
    data object Idle : DownloadProgressState()
    data class Preparing(
        val title: String,
        val qualityNote: String? = null,
        val serverStatusText: String? = null
    ) : DownloadProgressState()
    data class Downloading(
        val title: String,
        val progressPercent: Int,
        val speedText: String? = null,
        val qualityNote: String? = null,
        val serverStatusText: String? = null
    ) : DownloadProgressState()
    data class Converting(
        val title: String,
        val bitrateKbps: Int,
        val qualityNote: String? = null,
        val progressPercent: Int = 0,
        val showSlowHint: Boolean = false,
        val estimatedRemainingText: String? = null
    ) : DownloadProgressState()
    data class Completed(
        val title: String,
        val warningMessage: String? = null,
        val qualityNote: String? = null
    ) : DownloadProgressState()
    data class Failed(val title: String, val errorMessage: String) : DownloadProgressState()
}

/**
 * Aynı anda en fazla 3 eşzamanlı indirme görevini ve ilerleme durumunu temsil eder.
 */
data class DownloadTaskItem(
    val taskId: String,
    val track: YouTubeTrackResult,
    val mediaLabel: String,
    val state: DownloadProgressState,
    val isAudio: Boolean = true,
    val mp3Quality: Mp3Quality? = null,
    val videoOption: VideoResolutionOption? = null,
    val createdAtMs: Long = System.currentTimeMillis()
)

/**
 * Uygulama kapatılıp açıldığında "Şimdi" sekmesinde hatırlanacak son çalan parça durumu.
 */
@Serializable
data class LastPlayedTrackState(
    val trackId: String,
    val title: String,
    val artist: String,
    val thumbnailUrl: String = "",
    val positionMs: Long = 0L,
    val durationMs: Long = 0L,
    val localFilePath: String? = null,
    val videoWatchUrl: String? = null,
    val mediaTypeName: String = MediaType.AUDIO.name,
    val sourceTypeName: String = "LIBRARY"
)

/**
 * Kütüphanede listelenen yerel ses veya video dosyasını temsil eder.
 */
data class DownloadedMediaItem(
    val id: String,
    val displayName: String,
    val filePath: String,
    val sizeBytes: Long,
    val durationMs: Long,
    val mediaType: MediaType,
    val mimeType: String,
    val contentUri: Uri?,
    val fileUri: Uri?,
    val rmsAmplitude: Double? = null,
    val lastModifiedMs: Long = 0L,
    val artistName: String? = null,
    val artworkUri: String? = null
)

/**
 * Favoriler, çalma listeleri ve birleşik oynatma kuyruğu için kalıcı parça referansı.
 */
@Serializable
data class AuraTrackRef(
    val key: String,
    val title: String,
    val channelName: String,
    val thumbnailUrl: String = "",
    val durationMs: Long = 0L,
    val videoWatchUrl: String? = null,
    val localFilePath: String? = null,
    val mediaTypeName: String = MediaType.AUDIO.name
) {
    /**
     * Parçanın medya türünü güvenli biçimde döndürür.
     */
    fun mediaType(): MediaType = runCatching { MediaType.valueOf(mediaTypeName) }.getOrDefault(MediaType.AUDIO)
}

/**
 * Kullanıcının oluşturduğu yerel çalma listesini temsil eder.
 */
@Serializable
data class AuraPlaylist(
    val id: String,
    val name: String,
    val tracks: List<AuraTrackRef> = emptyList(),
    val createdAtMs: Long = System.currentTimeMillis()
)

/**
 * YouTube arama sonucunu kalıcı AuraTrackRef modeline dönüştürür.
 */
fun YouTubeTrackResult.toTrackRef(): AuraTrackRef = AuraTrackRef(
    key = videoWatchUrl,
    title = title,
    channelName = channelName,
    thumbnailUrl = thumbnailUrl,
    durationMs = (durationSeconds * 1000L).coerceAtLeast(0L),
    videoWatchUrl = videoWatchUrl,
    localFilePath = null,
    mediaTypeName = MediaType.AUDIO.name
)

/**
 * Kütüphane medya öğesini kalıcı AuraTrackRef modeline dönüştürür.
 */
fun DownloadedMediaItem.toTrackRef(defaultChannel: String): AuraTrackRef {
    val cleanTitle = displayName.substringBeforeLast('.').ifBlank { displayName }
    return AuraTrackRef(
        key = filePath.ifBlank { id },
        title = cleanTitle,
        channelName = artistName?.takeIf { it.isNotBlank() } ?: defaultChannel,
        thumbnailUrl = artworkUri.orEmpty(),
        durationMs = durationMs,
        videoWatchUrl = null,
        localFilePath = filePath.ifBlank { null },
        mediaTypeName = mediaType.name
    )
}
