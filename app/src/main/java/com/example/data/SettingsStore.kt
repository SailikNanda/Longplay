package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import org.json.JSONObject

private val Context.longplayDataStore: DataStore<Preferences> by preferencesDataStore(name = "longplay_prefs")

class SettingsStore(private val context: Context) {

    private object Keys {
        val YOUTUBE_API_KEY = stringPreferencesKey("longplay_youtube_key")
        val YOUTUBE_ID_CACHE = stringPreferencesKey("longplay_youtube_cache_json")
        val LIKED_TRACK_IDS = stringSetPreferencesKey("longplay_liked_tracks")
    }

    val youtubeApiKey: Flow<String> = context.longplayDataStore.data.map { prefs ->
        prefs[Keys.YOUTUBE_API_KEY].orEmpty()
    }

    val likedTrackIds: Flow<Set<String>> = context.longplayDataStore.data.map { prefs ->
        prefs[Keys.LIKED_TRACK_IDS].orEmpty()
    }

    val cachedYouTubeCount: Flow<Int> = context.longplayDataStore.data.map { prefs ->
        parseCacheJson(prefs[Keys.YOUTUBE_ID_CACHE]).size
    }

    suspend fun saveYoutubeApiKey(rawKey: String) {
        val cleaned = rawKey.trim()
        context.longplayDataStore.edit { prefs ->
            if (cleaned.isEmpty()) {
                prefs.remove(Keys.YOUTUBE_API_KEY)
            } else {
                prefs[Keys.YOUTUBE_API_KEY] = cleaned
            }
        }
    }

    suspend fun getCachedYoutubeId(queryKey: String): String? {
        val raw = context.longplayDataStore.data.first()[Keys.YOUTUBE_ID_CACHE]
        return parseCacheJson(raw)[queryKey.lowercase()]
    }

    suspend fun putCachedYoutubeId(queryKey: String, videoId: String) {
        val normalized = queryKey.lowercase()
        context.longplayDataStore.edit { prefs ->
            val current = parseCacheJson(prefs[Keys.YOUTUBE_ID_CACHE]).toMutableMap()
            // Cap persistent cache at 300 entries to prevent unbounded storage growth
            if (current.size >= 300 && !current.containsKey(normalized)) {
                val oldestKey = current.keys.firstOrNull()
                if (oldestKey != null) current.remove(oldestKey)
            }
            current[normalized] = videoId
            val json = JSONObject()
            current.forEach { (k, v) -> json.put(k, v) }
            prefs[Keys.YOUTUBE_ID_CACHE] = json.toString()
        }
    }

    suspend fun clearYoutubeCache() {
        context.longplayDataStore.edit { prefs ->
            prefs.remove(Keys.YOUTUBE_ID_CACHE)
        }
    }

    suspend fun toggleLikedTrack(trackId: String) {
        context.longplayDataStore.edit { prefs ->
            val current = prefs[Keys.LIKED_TRACK_IDS].orEmpty().toMutableSet()
            if (!current.add(trackId)) {
                current.remove(trackId)
            }
            prefs[Keys.LIKED_TRACK_IDS] = current
        }
    }

    private fun parseCacheJson(raw: String?): Map<String, String> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            val obj = JSONObject(raw)
            val result = LinkedHashMap<String, String>()
            val keys = obj.keys()
            while (keys.hasNext()) {
                val key = keys.next()
                val value = obj.optString(key)
                if (value.isNotBlank()) result[key] = value
            }
            result
        }.getOrDefault(emptyMap())
    }
}
