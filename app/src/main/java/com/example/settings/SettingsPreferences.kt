package com.example.settings

import android.app.LocaleManager
import android.content.Context
import android.os.Build
import android.os.LocaleList
import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.AuraThemeType
import com.example.data.AuraTrackRef
import com.example.data.DownloadServerMode
import com.example.data.LastPlayedTrackState
import com.example.data.LibrarySortOption
import com.example.data.Mp3Quality
import com.example.data.SearchHistoryHelper
import com.example.data.UriSchemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.Locale

private val Context.auraDataStore: DataStore<Preferences> by preferencesDataStore(name = "aura_settings")

/**
 * Kullanıcı tercihlerini, arama geçmişini, sıralama ölçütünü, seçilen temayı, ekolayzır ve ilk kurulum durumunu tutar.
 */
data class AuraSettingsState(
    val languageCode: String = "tr",
    val defaultMp3Quality: Mp3Quality = Mp3Quality.Q192,
    val darkMode: Boolean = true,
    val selectedTheme: AuraThemeType = AuraThemeType.AURORA,
    val uriSchemeMode: UriSchemeMode = UriSchemeMode.CONTENT,
    val librarySortOption: LibrarySortOption = LibrarySortOption.DATE_NEWEST,
    val onboardingCompleted: Boolean = false,
    val fastDownloadEnabled: Boolean = true,
    val downloadServerMode: DownloadServerMode = DownloadServerMode.AUTO,
    val eqEnabled: Boolean = false,
    val eqPresetIndex: Int = 0,
    val eqBandLevelsMb: List<Int> = listOf(0, 0, 0, 0, 0),
    val volumeNormalizationEnabled: Boolean = false,
    val discoveryModeEnabled: Boolean = false
)

/**
 * Tüm kalıcı ayarları ve arama geçmişini DataStore üzerinden yöneten depo sınıfı.
 */
class SettingsPreferences(private val context: Context) {

    companion object {
        private val KEY_LANGUAGE = stringPreferencesKey("language_code")
        private val KEY_MP3_QUALITY = intPreferencesKey("default_mp3_quality")
        private val KEY_DARK_MODE = booleanPreferencesKey("dark_mode")
        private val KEY_SELECTED_THEME = stringPreferencesKey("selected_theme")
        private val KEY_URI_SCHEME = stringPreferencesKey("uri_scheme_mode")
        private val KEY_LOCALE_INITIALIZED = booleanPreferencesKey("locale_initialized")
        private val KEY_SEARCH_HISTORY = stringPreferencesKey("search_history_json")
        private val KEY_LIBRARY_SORT = stringPreferencesKey("library_sort_option")
        private val KEY_ONBOARDING_COMPLETED = booleanPreferencesKey("onboarding_completed")
        private val KEY_FAST_DOWNLOAD = booleanPreferencesKey("fast_download_enabled")
        private val KEY_DOWNLOAD_SERVER = stringPreferencesKey("download_server_mode")
        private val KEY_EQ_ENABLED = booleanPreferencesKey("eq_enabled")
        private val KEY_EQ_PRESET_INDEX = intPreferencesKey("eq_preset_index")
        private val KEY_EQ_BAND_LEVELS = stringPreferencesKey("eq_band_levels_json")
        private val KEY_VOLUME_NORMALIZATION = booleanPreferencesKey("volume_normalization_enabled")
        private val KEY_LAST_PLAYED_TRACK = stringPreferencesKey("last_played_track_json")
        private val KEY_DISCOVERY_MODE = booleanPreferencesKey("discovery_mode_enabled")
        private val KEY_RECENTLY_PLAYED = stringPreferencesKey("recently_played_tracks_json")

        val SUPPORTED_LANGUAGES = listOf("tr", "en", "es", "ar", "ru")
        private val json = Json { ignoreUnknownKeys = true }
    }

    /**
     * Tüm ayar akışını DataStore üzerinden reaktif olarak yayınlar.
     */
    val settingsFlow: Flow<AuraSettingsState> = context.auraDataStore.data.map { prefs ->
        val savedLang = prefs[KEY_LANGUAGE] ?: resolveDefaultLanguage()
        val qualityVal = prefs[KEY_MP3_QUALITY] ?: Mp3Quality.Q192.kbps
        val dark = prefs[KEY_DARK_MODE] ?: true
        val themeName = prefs[KEY_SELECTED_THEME] ?: if (dark) AuraThemeType.AURORA.name else AuraThemeType.LIGHT.name
        val resolvedTheme = runCatching { AuraThemeType.valueOf(themeName) }
            .getOrDefault(AuraThemeType.AURORA)
        val schemeName = prefs[KEY_URI_SCHEME] ?: UriSchemeMode.CONTENT.name
        val sortName = prefs[KEY_LIBRARY_SORT] ?: LibrarySortOption.DATE_NEWEST.name
        val serverName = prefs[KEY_DOWNLOAD_SERVER] ?: DownloadServerMode.AUTO.name
        val eqBands = prefs[KEY_EQ_BAND_LEVELS]?.let { raw ->
            runCatching { json.decodeFromString<List<Int>>(raw) }.getOrNull()
        }?.takeIf { it.size == 5 } ?: listOf(0, 0, 0, 0, 0)

        AuraSettingsState(
            languageCode = savedLang,
            defaultMp3Quality = Mp3Quality.fromKbps(qualityVal),
            darkMode = resolvedTheme != AuraThemeType.LIGHT,
            selectedTheme = resolvedTheme,
            uriSchemeMode = runCatching { UriSchemeMode.valueOf(schemeName) }
                .getOrDefault(UriSchemeMode.CONTENT),
            librarySortOption = runCatching { LibrarySortOption.valueOf(sortName) }
                .getOrDefault(LibrarySortOption.DATE_NEWEST),
            onboardingCompleted = prefs[KEY_ONBOARDING_COMPLETED] ?: false,
            fastDownloadEnabled = prefs[KEY_FAST_DOWNLOAD] ?: true,
            downloadServerMode = runCatching { DownloadServerMode.valueOf(serverName) }
                .getOrDefault(DownloadServerMode.AUTO),
            eqEnabled = prefs[KEY_EQ_ENABLED] ?: false,
            eqPresetIndex = prefs[KEY_EQ_PRESET_INDEX] ?: 0,
            eqBandLevelsMb = eqBands,
            volumeNormalizationEnabled = prefs[KEY_VOLUME_NORMALIZATION] ?: false,
            discoveryModeEnabled = prefs[KEY_DISCOVERY_MODE] ?: false
        )
    }

    /**
     * Son çalınan parçaları reaktif olarak yayınlar.
     */
    val recentlyPlayedFlow: Flow<List<AuraTrackRef>> = context.auraDataStore.data.map { prefs ->
        val raw = prefs[KEY_RECENTLY_PLAYED] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<AuraTrackRef>>(raw) }.getOrDefault(emptyList())
    }

    /**
     * Son 20 arama sorgusunu en yeniden en eskiye sırayla yayınlar.
     */
    val searchHistoryFlow: Flow<List<String>> = context.auraDataStore.data.map { prefs ->
        val raw = prefs[KEY_SEARCH_HISTORY] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<String>>(raw) }.getOrDefault(emptyList())
    }

    /**
     * Uygulama yeniden açıldığında "Şimdi" sekmesinde gösterilecek son çalan parça durumunu yayınlar.
     */
    val lastPlayedTrackFlow: Flow<LastPlayedTrackState?> = context.auraDataStore.data.map { prefs ->
        val raw = prefs[KEY_LAST_PLAYED_TRACK] ?: return@map null
        runCatching { json.decodeFromString<LastPlayedTrackState>(raw) }.getOrNull()
    }

    /**
     * Arama sorgusunu geçmişin en başına kaydeder (en fazla 20 öğe).
     */
    suspend fun addSearchQuery(query: String) {
        if (query.isBlank()) return
        context.auraDataStore.edit { prefs ->
            val current = prefs[KEY_SEARCH_HISTORY]?.let {
                runCatching { json.decodeFromString<List<String>>(it) }.getOrDefault(emptyList())
            } ?: emptyList()
            val updated = SearchHistoryHelper.addQuery(current, query)
            prefs[KEY_SEARCH_HISTORY] = json.encodeToString(updated)
        }
    }

    /**
     * Tek bir arama geçmişi öğesini DataStore'dan siler.
     */
    suspend fun removeSearchHistoryItem(query: String) {
        context.auraDataStore.edit { prefs ->
            val current = prefs[KEY_SEARCH_HISTORY]?.let {
                runCatching { json.decodeFromString<List<String>>(it) }.getOrDefault(emptyList())
            } ?: emptyList()
            val updated = SearchHistoryHelper.removeQuery(current, query)
            prefs[KEY_SEARCH_HISTORY] = json.encodeToString(updated)
        }
    }

    /**
     * Tüm arama geçmişini temizler.
     */
    suspend fun clearSearchHistory() {
        context.auraDataStore.edit { prefs ->
            prefs[KEY_SEARCH_HISTORY] = json.encodeToString(emptyList<String>())
        }
    }

    /**
     * İlk açılışta cihaz dilini kontrol eder; desteklenen 5 dilden biri değilse Türkçe varsayar.
     */
    suspend fun ensureInitialLocaleApplied() {
        val prefs = context.auraDataStore.data.first()
        val initialized = prefs[KEY_LOCALE_INITIALIZED] ?: false
        val targetLang = if (initialized) {
            prefs[KEY_LANGUAGE] ?: resolveDefaultLanguage()
        } else {
            val detected = resolveDefaultLanguage()
            context.auraDataStore.edit { mutable ->
                mutable[KEY_LANGUAGE] = detected
                mutable[KEY_LOCALE_INITIALIZED] = true
            }
            detected
        }
        applyLocaleToSystem(targetLang)
    }

    /**
     * Cihazın mevcut dilini döndürür; desteklenmiyorsa varsayılan olarak "tr" döner.
     */
    fun resolveDefaultLanguage(): String {
        val deviceLang = Locale.getDefault().language.lowercase(Locale.ROOT)
        return if (deviceLang in SUPPORTED_LANGUAGES) deviceLang else "tr"
    }

    /**
     * Seçilen dili DataStore'a kaydeder ve yeniden başlatma olmadan uygular.
     */
    suspend fun setLanguage(languageCode: String) {
        val normalized = if (languageCode in SUPPORTED_LANGUAGES) languageCode else "tr"
        context.auraDataStore.edit { prefs ->
            prefs[KEY_LANGUAGE] = normalized
            prefs[KEY_LOCALE_INITIALIZED] = true
        }
        applyLocaleToSystem(normalized)
    }

    /**
     * Android 13+ üzerinde LocaleManager, daha eski sürümlerde AppCompatDelegate ile dili günceller.
     */
    fun applyLocaleToSystem(languageCode: String) {
        val currentTags = AppCompatDelegate.getApplicationLocales().toLanguageTags()
        if (currentTags == languageCode) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val localeManager = context.getSystemService(LocaleManager::class.java)
            localeManager?.applicationLocales = LocaleList.forLanguageTags(languageCode)
        }
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(languageCode))
    }

    /**
     * Varsayılan MP3 indirme kalitesini DataStore'a kaydeder.
     */
    suspend fun setDefaultMp3Quality(quality: Mp3Quality) {
        context.auraDataStore.edit { prefs ->
            prefs[KEY_MP3_QUALITY] = quality.kbps
        }
    }

    /**
     * Karanlık/Aydınlık mod anahtarını günceller ve uyumlu temaya geçirir.
     */
    suspend fun setDarkMode(enabled: Boolean) {
        context.auraDataStore.edit { prefs ->
            prefs[KEY_DARK_MODE] = enabled
            val currentTheme = prefs[KEY_SELECTED_THEME]?.let {
                runCatching { AuraThemeType.valueOf(it) }.getOrNull()
            } ?: AuraThemeType.AURORA
            prefs[KEY_SELECTED_THEME] = if (enabled) {
                if (currentTheme == AuraThemeType.LIGHT) AuraThemeType.AURORA.name else currentTheme.name
            } else {
                AuraThemeType.LIGHT.name
            }
        }
    }

    /**
     * Seçilen temayı DataStore'a kaydeder ve karanlık mod bayrağını eşitler.
     */
    suspend fun setSelectedTheme(theme: AuraThemeType) {
        context.auraDataStore.edit { prefs ->
            prefs[KEY_SELECTED_THEME] = theme.name
            prefs[KEY_DARK_MODE] = theme != AuraThemeType.LIGHT
        }
    }

    /**
     * Kütüphane oynatıcısı için URI şeması (content:// veya file://) tercihini kaydeder.
     */
    suspend fun setUriSchemeMode(mode: UriSchemeMode) {
        context.auraDataStore.edit { prefs ->
            prefs[KEY_URI_SCHEME] = mode.name
        }
    }

    /**
     * Kütüphane sıralama ölçütünü DataStore'a kaydeder.
     */
    suspend fun setLibrarySortOption(option: LibrarySortOption) {
        context.auraDataStore.edit { prefs ->
            prefs[KEY_LIBRARY_SORT] = option.name
        }
    }

    /**
     * İlk açılış tanıtım (onboarding) tamamlanma durumunu kaydeder.
     */
    suspend fun setOnboardingCompleted(completed: Boolean) {
        context.auraDataStore.edit { prefs ->
            prefs[KEY_ONBOARDING_COMPLETED] = completed
        }
    }

    /**
     * Hızlı İndir (Fast Download) tercihini kaydeder.
     */
    suspend fun setFastDownloadEnabled(enabled: Boolean) {
        context.auraDataStore.edit { prefs ->
            prefs[KEY_FAST_DOWNLOAD] = enabled
        }
    }

    /**
     * İndirme sunucusu tercihini (Otomatik, Doğrudan YouTube, Piped/Invidious) kaydeder.
     */
    suspend fun setDownloadServerMode(mode: DownloadServerMode) {
        context.auraDataStore.edit { prefs ->
            prefs[KEY_DOWNLOAD_SERVER] = mode.name
        }
    }

    /**
     * Ekolayzır açık/kapalı, ön ayar indeksi ve 5 bant seviyesini kaydeder.
     */
    suspend fun setEqualizerState(enabled: Boolean, presetIndex: Int, bandLevelsMb: List<Int>) {
        context.auraDataStore.edit { prefs ->
            prefs[KEY_EQ_ENABLED] = enabled
            prefs[KEY_EQ_PRESET_INDEX] = presetIndex
            prefs[KEY_EQ_BAND_LEVELS] = json.encodeToString(bandLevelsMb)
        }
    }

    /**
     * LoudnessEnhancer tabanlı ses seviyesi eşitleme tercihini DataStore'a kaydeder.
     */
    suspend fun setVolumeNormalizationEnabled(enabled: Boolean) {
        context.auraDataStore.edit { prefs ->
            prefs[KEY_VOLUME_NORMALIZATION] = enabled
        }
    }

    /**
     * Son çalan parçayı (kimlik, başlık, sanatçı, kapak, konum) DataStore'a kalıcı olarak kaydeder.
     */
    suspend fun setLastPlayedTrack(state: LastPlayedTrackState) {
        context.auraDataStore.edit { prefs ->
            prefs[KEY_LAST_PLAYED_TRACK] = json.encodeToString(state)
        }
    }

    /**
     * Kayıtlı son çalan parça bilgisini DataStore'dan temizler.
     */
    suspend fun clearLastPlayedTrack() {
        context.auraDataStore.edit { prefs ->
            prefs.remove(KEY_LAST_PLAYED_TRACK)
        }
    }

    /**
     * Keşif Modu (Discovery Mode) tercihini kaydeder.
     */
    suspend fun setDiscoveryMode(enabled: Boolean) {
        context.auraDataStore.edit { prefs ->
            prefs[KEY_DISCOVERY_MODE] = enabled
        }
    }

    /**
     * Çalınan parçayı son çalanlar listesine (en fazla 15 öğe) kaydeder.
     */
    suspend fun addRecentlyPlayedTrack(track: AuraTrackRef) {
        context.auraDataStore.edit { prefs ->
            val current = prefs[KEY_RECENTLY_PLAYED]?.let { raw ->
                runCatching { json.decodeFromString<List<AuraTrackRef>>(raw) }.getOrDefault(emptyList())
            } ?: emptyList()
            val updated = listOf(track) + current.filterNot { it.key == track.key }
            prefs[KEY_RECENTLY_PLAYED] = json.encodeToString(updated.take(15))
        }
    }
}
