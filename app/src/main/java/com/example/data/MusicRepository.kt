package com.example.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

data class SearchResponse(
    val tracks: List<Track>,
    val partialWarning: String? = null
)

class MusicRepository(
    private val settingsStore: SettingsStore
) {
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .callTimeout(20, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    // In-memory 10-minute cache for trending tracks to eliminate redundant network fetches
    @Volatile
    private var cachedTrending: List<Track> = emptyList()

    @Volatile
    private var trendingFetchedAtMs: Long = 0L

    // Session negative cache for YouTube lookups so failed tracks do not repeatedly consume quota
    private val failedYoutubeLookups = ConcurrentHashMap<String, YouTubeLookupResult>()

    fun clearSessionCaches() {
        failedYoutubeLookups.clear()
        trendingFetchedAtMs = 0L
    }

    suspend fun fetchTrending(forceRefresh: Boolean = false): Result<List<Track>> {
        val now = System.currentTimeMillis()
        if (!forceRefresh && cachedTrending.isNotEmpty() && (now - trendingFetchedAtMs) < TRENDING_TTL_MS) {
            return Result.success(cachedTrending)
        }
        return withContext(Dispatchers.IO) {
            runCatching {
                val url = "$AUDIUS_API_BASE/tracks/trending".toHttpUrl().newBuilder()
                    .addQueryParameter("app_name", APP_NAME)
                    .addQueryParameter("limit", "24")
                    .build()
                val body = executeGetWithRetry(url.toString())
                val parsed = parseAudiusTracks(body)
                if (parsed.isNotEmpty()) {
                    cachedTrending = parsed
                    trendingFetchedAtMs = System.currentTimeMillis()
                }
                parsed
            }.onFailure { if (it is CancellationException) throw it }
        }
    }

    suspend fun searchMusic(rawQuery: String): Result<SearchResponse> = coroutineScope {
        val query = rawQuery.trim()
        if (query.length < 2) return@coroutineScope Result.success(SearchResponse(emptyList()))

        val audiusDeferred = async(Dispatchers.IO) {
            runCatching { searchAudius(query) }
                .onFailure { if (it is CancellationException) throw it }
        }
        val itunesDeferred = async(Dispatchers.IO) {
            runCatching { searchItunes(query) }
                .onFailure { if (it is CancellationException) throw it }
        }

        val audiusResult = audiusDeferred.await()
        val itunesResult = itunesDeferred.await()

        val audiusTracks = audiusResult.getOrDefault(emptyList())
        val itunesTracks = itunesResult.getOrDefault(emptyList())

        if (audiusResult.isFailure && itunesResult.isFailure) {
            return@coroutineScope Result.failure(
                audiusResult.exceptionOrNull() ?: itunesResult.exceptionOrNull() ?: IllegalStateException("Search failed")
            )
        }

        val partialWarning = when {
            audiusResult.isFailure -> "Audius catalog is temporarily unavailable; showing mainstream previews."
            itunesResult.isFailure -> "iTunes previews are temporarily unavailable; showing Audius full tracks."
            else -> null
        }

        // Deduplicate by normalized title + artist, prioritizing full-length Audius tracks over 30s previews
        val seenKeys = HashSet<String>()
        val merged = ArrayList<Track>(audiusTracks.size + itunesTracks.size)

        // Interleave top mainstream results cleanly while preferring full tracks on collisions
        val audiusByKey = audiusTracks.associateBy { normalizeTrackKey(it.title, it.artist) }
        for (track in itunesTracks) {
            val key = normalizeTrackKey(track.title, track.artist)
            val fullAlternative = audiusByKey[key]
            if (fullAlternative != null && seenKeys.add(key)) {
                merged.add(fullAlternative)
            } else if (seenKeys.add(key)) {
                merged.add(track)
            }
        }
        for (track in audiusTracks) {
            val key = normalizeTrackKey(track.title, track.artist)
            if (seenKeys.add(key)) {
                merged.add(track)
            }
        }

        Result.success(SearchResponse(tracks = merged, partialWarning = partialWarning))
    }

    suspend fun findYoutubeVideoId(title: String, artist: String, apiKey: String): YouTubeLookupResult {
        val cleanKey = apiKey.trim()
        if (cleanKey.isEmpty()) return YouTubeLookupResult.NotFound

        val queryKey = "${title.trim()} ${artist.trim()}".lowercase()

        // 1. Check persistent DataStore cache first (never burns quota)
        settingsStore.getCachedYoutubeId(queryKey)?.let { cachedId ->
            return YouTubeLookupResult.Success(cachedId)
        }

        // 2. Check session negative cache (keyed by apiKey prefix so changing key retries immediately)
        val negativeKey = "${cleanKey.take(12)}:$queryKey"
        failedYoutubeLookups[negativeKey]?.let { return it }

        // 3. Query YouTube Data API v3
        return withContext(Dispatchers.IO) {
            try {
                val url = "https://www.googleapis.com/youtube/v3/search".toHttpUrl().newBuilder()
                    .addQueryParameter("part", "snippet")
                    .addQueryParameter("type", "video")
                    .addQueryParameter("videoEmbeddable", "true")
                    .addQueryParameter("maxResults", "1")
                    .addQueryParameter("q", "$title $artist audio")
                    .addQueryParameter("key", cleanKey)
                    .build()

                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", USER_AGENT)
                    .get()
                    .build()

                client.newCall(request).execute().use { response ->
                    val bodyString = response.body?.string().orEmpty()
                    if (!response.isSuccessful) {
                        val result = when (response.code) {
                            400, 401 -> YouTubeLookupResult.AuthOrQuotaError(
                                "YouTube rejected the API key. Double-check it in Settings."
                            )
                            403 -> {
                                val reason = extractYouTubeErrorReason(bodyString)
                                if (reason.contains("quota", ignoreCase = true)) {
                                    YouTubeLookupResult.AuthOrQuotaError(
                                        "Daily YouTube API lookup quota reached. Playing 30s previews until reset."
                                    )
                                } else {
                                    YouTubeLookupResult.AuthOrQuotaError(
                                        "YouTube API v3 isn't enabled for this key or access is restricted."
                                    )
                                }
                            }
                            else -> YouTubeLookupResult.NetworkError
                        }
                        if (result !is YouTubeLookupResult.NetworkError) {
                            failedYoutubeLookups[negativeKey] = result
                        }
                        return@withContext result
                    }

                    val json = JSONObject(bodyString)
                    val items = json.optJSONArray("items")
                    val videoId = items?.optJSONObject(0)
                        ?.optJSONObject("id")
                        ?.optString("videoId")
                        ?.takeIf { it.isNotBlank() }

                    if (videoId != null) {
                        settingsStore.putCachedYoutubeId(queryKey, videoId)
                        YouTubeLookupResult.Success(videoId)
                    } else {
                        failedYoutubeLookups[negativeKey] = YouTubeLookupResult.NotFound
                        YouTubeLookupResult.NotFound
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                YouTubeLookupResult.NetworkError
            }
        }
    }

    private fun searchAudius(query: String): List<Track> {
        val url = "$AUDIUS_API_BASE/tracks/search".toHttpUrl().newBuilder()
            .addQueryParameter("app_name", APP_NAME)
            .addQueryParameter("limit", "25")
            .addQueryParameter("query", query)
            .build()
        val body = executeGetWithRetry(url.toString())
        return parseAudiusTracks(body)
    }

    private fun searchItunes(query: String): List<Track> {
        val url = "https://itunes.apple.com/search".toHttpUrl().newBuilder()
            .addQueryParameter("media", "music")
            .addQueryParameter("entity", "song")
            .addQueryParameter("limit", "25")
            .addQueryParameter("term", query)
            .build()
        val body = executeGetWithRetry(url.toString())
        val root = JSONObject(body)
        val results = root.optJSONArray("results") ?: return emptyList()
        val tracks = ArrayList<Track>(results.length())
        for (i in 0 until results.length()) {
            val obj = results.optJSONObject(i) ?: continue
            val previewUrl = obj.optString("previewUrl").takeIf { it.startsWith("https://") } ?: continue
            val trackId = obj.optLong("trackId", -1L)
            if (trackId <= 0L) continue
            val title = obj.optString("trackName").takeIf { it.isNotBlank() } ?: continue
            val artist = obj.optString("artistName").takeIf { it.isNotBlank() } ?: "Unknown artist"
            val album = obj.optString("collectionName").takeIf { it.isNotBlank() } ?: "Single"
            val artwork = obj.optString("artworkUrl100")
                .takeIf { it.startsWith("https://") }
                ?.replace("100x100", "600x600")
            tracks.add(
                Track(
                    id = "it-$trackId",
                    title = title,
                    artist = artist,
                    album = album,
                    streamUrl = previewUrl,
                    hue = ((i * 47) % 360).toFloat(),
                    artworkUrl = artwork,
                    durationSec = 30,
                    isPreview = true,
                    source = TrackSource.ITUNES
                )
            )
        }
        return tracks
    }

    private fun parseAudiusTracks(body: String): List<Track> {
        val root = JSONObject(body)
        val data = root.optJSONArray("data") ?: return emptyList()
        val tracks = ArrayList<Track>(data.length())
        for (i in 0 until data.length()) {
            val obj = data.optJSONObject(i) ?: continue
            val id = obj.optString("id").takeIf { it.isNotBlank() } ?: continue
            val title = obj.optString("title").takeIf { it.isNotBlank() } ?: continue
            val userObj = obj.optJSONObject("user")
            val artist = userObj?.optString("name")?.takeIf { it.isNotBlank() } ?: "Independent Artist"
            val genre = obj.optString("genre").takeIf { it.isNotBlank() } ?: "Single"
            val duration = obj.optInt("duration", 0).coerceAtLeast(0)
            val artworkObj = obj.optJSONObject("artwork")
            val artwork = (artworkObj?.optString("480x480")?.takeIf { it.startsWith("https://") })
                ?: (artworkObj?.optString("150x150")?.takeIf { it.startsWith("https://") })
            val streamUrl = "$AUDIUS_API_BASE/tracks/$id/stream?app_name=$APP_NAME"
            tracks.add(
                Track(
                    id = "au-$id",
                    title = title,
                    artist = artist,
                    album = genre,
                    streamUrl = streamUrl,
                    hue = ((i * 47) % 360).toFloat(),
                    artworkUrl = artwork,
                    durationSec = duration,
                    isPreview = false,
                    source = TrackSource.AUDIUS
                )
            )
        }
        return tracks
    }

    private fun executeGetWithRetry(url: String): String {
        var lastError: Exception? = null
        repeat(2) { attempt ->
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("Accept", "application/json")
                    .header("User-Agent", USER_AGENT)
                    .get()
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        throw IllegalStateException("HTTP ${response.code}")
                    }
                    return response.body?.string().orEmpty()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                lastError = e
                if (attempt == 0) Thread.sleep(250)
            }
        }
        throw lastError ?: IllegalStateException("Network request failed")
    }

    private fun extractYouTubeErrorReason(body: String): String {
        return runCatching {
            val err = JSONObject(body).optJSONObject("error")
            val errors = err?.optJSONArray("errors")
            val reason = errors?.optJSONObject(0)?.optString("reason").orEmpty()
            val message = err?.optString("message").orEmpty()
            "$reason $message"
        }.getOrDefault("")
    }

    private fun normalizeTrackKey(title: String, artist: String): String {
        return "${title.lowercase().trim()}|${artist.lowercase().trim()}"
            .replace(Regex("\\s+"), " ")
    }

    companion object {
        private const val AUDIUS_API_BASE = "https://api.audius.co/v1"
        private const val APP_NAME = "Longplay"
        private const val USER_AGENT = "LongplayAndroid/1.0"
        private const val TRENDING_TTL_MS = 10 * 60 * 1000L
    }
}
