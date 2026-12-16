package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.util.UUID

private val Context.collectionsDataStore: DataStore<Preferences> by preferencesDataStore(name = "aura_collections")

/**
 * Favori şarkıları ve çalma listelerini DataStore üzerinde JSON olarak kalıcı biçimde saklayan depo.
 */
class CollectionsRepository(private val context: Context) {

    companion object {
        private val KEY_FAVORITES_JSON = stringPreferencesKey("favorites_json")
        private val KEY_PLAYLISTS_JSON = stringPreferencesKey("playlists_json")

        private val json = Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }
    }

    /**
     * Kayıtlı tüm favori parçaları reaktif olarak yayınlar.
     */
    val favoritesFlow: Flow<List<AuraTrackRef>> = context.collectionsDataStore.data.map { prefs ->
        val raw = prefs[KEY_FAVORITES_JSON] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<AuraTrackRef>>(raw) }.getOrDefault(emptyList())
    }

    /**
     * Kayıtlı tüm çalma listelerini reaktif olarak yayınlar.
     */
    val playlistsFlow: Flow<List<AuraPlaylist>> = context.collectionsDataStore.data.map { prefs ->
        val raw = prefs[KEY_PLAYLISTS_JSON] ?: return@map emptyList()
        runCatching { json.decodeFromString<List<AuraPlaylist>>(raw) }.getOrDefault(emptyList())
    }

    /**
     * Verilen parçayı favorilere ekler veya zaten favoriyse çıkarır.
     * İşlem sonrası parçanın favori olup olmadığını döndürür.
     */
    suspend fun toggleFavorite(track: AuraTrackRef): Boolean {
        var nowFavorited = false
        context.collectionsDataStore.edit { prefs ->
            val current = decodeFavorites(prefs[KEY_FAVORITES_JSON]).toMutableList()
            val existingIdx = current.indexOfFirst { it.key == track.key }
            if (existingIdx >= 0) {
                current.removeAt(existingIdx)
                nowFavorited = false
            } else {
                current.add(0, track)
                nowFavorited = true
            }
            prefs[KEY_FAVORITES_JSON] = json.encodeToString(current)
        }
        return nowFavorited
    }

    /**
     * Verilen isimle yeni bir boş çalma listesi oluşturur ve döndürür.
     */
    suspend fun createPlaylist(name: String): AuraPlaylist {
        val trimmed = name.trim()
        val created = AuraPlaylist(
            id = UUID.randomUUID().toString(),
            name = trimmed,
            tracks = emptyList(),
            createdAtMs = System.currentTimeMillis()
        )
        context.collectionsDataStore.edit { prefs ->
            val current = decodePlaylists(prefs[KEY_PLAYLISTS_JSON]).toMutableList()
            current.add(0, created)
            prefs[KEY_PLAYLISTS_JSON] = json.encodeToString(current)
        }
        return created
    }

    /**
     * Yeni çalma listesi oluşturur ve verilen parçayı ilk öğe olarak içine ekler.
     */
    suspend fun createPlaylistWithTrack(name: String, track: AuraTrackRef): AuraPlaylist {
        val trimmed = name.trim()
        val created = AuraPlaylist(
            id = UUID.randomUUID().toString(),
            name = trimmed,
            tracks = listOf(track),
            createdAtMs = System.currentTimeMillis()
        )
        context.collectionsDataStore.edit { prefs ->
            val current = decodePlaylists(prefs[KEY_PLAYLISTS_JSON]).toMutableList()
            current.add(0, created)
            prefs[KEY_PLAYLISTS_JSON] = json.encodeToString(current)
        }
        return created
    }

    /**
     * Belirtilen kimlikteki çalma listesini siler.
     */
    suspend fun deletePlaylist(playlistId: String) {
        context.collectionsDataStore.edit { prefs ->
            val current = decodePlaylists(prefs[KEY_PLAYLISTS_JSON]).filterNot { it.id == playlistId }
            prefs[KEY_PLAYLISTS_JSON] = json.encodeToString(current)
        }
    }

    /**
     * Verilen parçayı belirtilen çalma listesine ekler (zaten varsa eklemez).
     */
    suspend fun addTrackToPlaylist(playlistId: String, track: AuraTrackRef): Boolean {
        var added = false
        context.collectionsDataStore.edit { prefs ->
            val current = decodePlaylists(prefs[KEY_PLAYLISTS_JSON]).map { playlist ->
                if (playlist.id == playlistId) {
                    if (playlist.tracks.any { it.key == track.key }) {
                        playlist
                    } else {
                        added = true
                        playlist.copy(tracks = playlist.tracks + track)
                    }
                } else {
                    playlist
                }
            }
            prefs[KEY_PLAYLISTS_JSON] = json.encodeToString(current)
        }
        return added
    }

    /**
     * Belirtilen çalma listesinden verilen anahtara sahip parçayı çıkarır.
     */
    suspend fun removeTrackFromPlaylist(playlistId: String, trackKey: String) {
        context.collectionsDataStore.edit { prefs ->
            val current = decodePlaylists(prefs[KEY_PLAYLISTS_JSON]).map { playlist ->
                if (playlist.id == playlistId) {
                    playlist.copy(tracks = playlist.tracks.filterNot { it.key == trackKey })
                } else {
                    playlist
                }
            }
            prefs[KEY_PLAYLISTS_JSON] = json.encodeToString(current)
        }
    }

    /**
     * Silinen bir parçayı hem favorilerden hem de tüm çalma listelerinden kalıcı olarak temizler.
     */
    suspend fun removeTrackFromAllCollections(keysToRemove: Set<String>) {
        if (keysToRemove.isEmpty()) return
        context.collectionsDataStore.edit { prefs ->
            val updatedFavorites = decodeFavorites(prefs[KEY_FAVORITES_JSON]).filterNot { track ->
                track.key in keysToRemove || (track.localFilePath != null && track.localFilePath in keysToRemove)
            }
            prefs[KEY_FAVORITES_JSON] = json.encodeToString(updatedFavorites)

            val updatedPlaylists = decodePlaylists(prefs[KEY_PLAYLISTS_JSON]).map { playlist ->
                val filteredTracks = playlist.tracks.filterNot { track ->
                    track.key in keysToRemove || (track.localFilePath != null && track.localFilePath in keysToRemove)
                }
                if (filteredTracks.size == playlist.tracks.size) {
                    playlist
                } else {
                    playlist.copy(tracks = filteredTracks)
                }
            }
            prefs[KEY_PLAYLISTS_JSON] = json.encodeToString(updatedPlaylists)
        }
    }

    /**
     * JSON metninden favori listesini güvenli biçimde çözer.
     */
    private fun decodeFavorites(raw: String?): List<AuraTrackRef> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<AuraTrackRef>>(raw) }.getOrDefault(emptyList())
    }

    /**
     * JSON metninden çalma listelerini güvenli biçimde çözer.
     */
    private fun decodePlaylists(raw: String?): List<AuraPlaylist> {
        if (raw.isNullOrBlank()) return emptyList()
        return runCatching { json.decodeFromString<List<AuraPlaylist>>(raw) }.getOrDefault(emptyList())
    }
}
