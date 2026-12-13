package com.example.data

import androidx.annotation.DrawableRes
import com.example.R

enum class TrackSource {
    CURATED,
    AUDIUS,
    ITUNES
}

enum class RepeatMode {
    OFF,
    ALL,
    ONE;

    fun next(): RepeatMode = when (this) {
        OFF -> ALL
        ALL -> ONE
        ONE -> OFF
    }
}

enum class SearchFilter(val label: String) {
    ALL("All"),
    FULL_TRACKS("Full tracks"),
    PREVIEWS("30s previews")
}

data class Track(
    val id: String,
    val title: String,
    val artist: String,
    val album: String,
    val streamUrl: String,
    val hue: Float,
    val artworkUrl: String? = null,
    @DrawableRes val coverDrawableRes: Int? = null,
    val durationSec: Int = 0,
    val isPreview: Boolean = false,
    val source: TrackSource = TrackSource.CURATED
)

data class Playlist(
    val id: String,
    val name: String,
    val description: String,
    val trackIds: List<String>,
    val hue: Float,
    @DrawableRes val coverDrawableRes: Int
)

sealed interface YouTubeLookupResult {
    data class Success(val videoId: String) : YouTubeLookupResult
    data class AuthOrQuotaError(val message: String) : YouTubeLookupResult
    data object NotFound : YouTubeLookupResult
    data object NetworkError : YouTubeLookupResult
}

object CuratedCatalog {
    private val rawTracks = listOf(
        Triple("Slow Tide", "Marlow Veil", "Night Harbors") to 372,
        Triple("Paper Satellites", "Ines Okoro", "Low Orbit") to 425,
        Triple("Amber Hours", "The Quiet Rooms", "Late Light") to 344,
        Triple("Northbound", "Marlow Veil", "Night Harbors") to 302,
        Triple("Glass Garden", "Theo Lindqvist", "Greenhouse") to 353,
        Triple("Static Bloom", "Ines Okoro", "Low Orbit") to 279,
        Triple("Long Way Home", "The Quiet Rooms", "Late Light") to 420,
        Triple("Copper Sky", "Dune Assembly", "Mirage") to 325,
        Triple("Driftwood", "Theo Lindqvist", "Greenhouse") to 389,
        Triple("Midnight Transit", "Dune Assembly", "Mirage") to 527,
        Triple("Soft Machines", "Ines Okoro", "Low Orbit") to 350,
        Triple("Harbor Lights", "Marlow Veil", "Night Harbors") to 315,
        Triple("Evergreen", "Theo Lindqvist", "Greenhouse") to 362,
        Triple("Cinder Road", "Dune Assembly", "Mirage") to 412,
        Triple("Last Train", "The Quiet Rooms", "Late Light") to 348,
        Triple("Afterglow", "Marlow Veil", "Night Harbors") to 440,
    )

    private val albumArtByAlbum = mapOf(
        "Night Harbors" to R.drawable.img_playlist_deep_focus_1797111475860,
        "Low Orbit" to R.drawable.img_playlist_slow_morning_1797111477049,
        "Late Light" to R.drawable.img_playlist_everything_1797111476763,
        "Greenhouse" to R.drawable.img_playlist_deep_focus_1797111475860,
        "Mirage" to R.drawable.img_playlist_night_drive_1797111476584,
    )

    val tracks: List<Track> = rawTracks.mapIndexed { index, (meta, duration) ->
        val (title, artist, album) = meta
        val trackNumber = index + 1
        Track(
            id = "lp-$trackNumber",
            title = title,
            artist = artist,
            album = album,
            streamUrl = "https://www.soundhelix.com/examples/mp3/SoundHelix-Song-$trackNumber.mp3",
            hue = ((index * 47) % 360).toFloat(),
            coverDrawableRes = albumArtByAlbum[album],
            durationSec = duration,
            isPreview = false,
            source = TrackSource.CURATED
        )
    }

    val playlists: List<Playlist> = listOf(
        Playlist(
            id = "deep-focus",
            name = "Deep Focus",
            description = "Long, steady tracks for hours of work.",
            trackIds = listOf("lp-1", "lp-3", "lp-5", "lp-9", "lp-13", "lp-16"),
            hue = 210f,
            coverDrawableRes = R.drawable.img_playlist_deep_focus_1797111475860
        ),
        Playlist(
            id = "night-drive",
            name = "Night Drive",
            description = "Open roads after dark.",
            trackIds = listOf("lp-4", "lp-8", "lp-10", "lp-12", "lp-14"),
            hue = 280f,
            coverDrawableRes = R.drawable.img_playlist_night_drive_1797111476584
        ),
        Playlist(
            id = "slow-morning",
            name = "Slow Morning",
            description = "Coffee, light, and nowhere to be.",
            trackIds = listOf("lp-2", "lp-7", "lp-11", "lp-15"),
            hue = 35f,
            coverDrawableRes = R.drawable.img_playlist_slow_morning_1797111477049
        ),
        Playlist(
            id = "everything",
            name = "Everything",
            description = "The whole curated library, start to finish.",
            trackIds = tracks.map { it.id },
            hue = 150f,
            coverDrawableRes = R.drawable.img_playlist_everything_1797111476763
        )
    )

    val discoveryMoods: List<String> = listOf(
        "Ambient",
        "Lo-Fi",
        "Synthwave",
        "Jazz",
        "Acoustic",
        "Electronic",
        "Indie",
        "Piano"
    )

    fun tracksForPlaylist(playlist: Playlist): List<Track> {
        val byId = tracks.associateBy { it.id }
        return playlist.trackIds.mapNotNull { byId[it] }
    }
}

fun formatTimeSeconds(totalSeconds: Long): String {
    if (totalSeconds <= 0L) return "0:00"
    val hours = totalSeconds / 3600
    val minutes = (totalSeconds % 3600) / 60
    val seconds = totalSeconds % 60
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, minutes, seconds)
    } else {
        "%d:%02d".format(minutes, seconds)
    }
}

fun formatTimeMillis(millis: Long): String = formatTimeSeconds((millis / 1000L).coerceAtLeast(0L))
