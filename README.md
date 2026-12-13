# Longplay (Android)

Longplay is a native Android music streaming app built with **Kotlin**, **Jetpack Compose**, **Material 3**, and **Media3 ExoPlayer**.

## Features
- **Curated Mood Playlists**: *Deep Focus*, *Night Drive*, *Slow Morning*, and *Everything* with custom editorial cover art and instant playback.
- **Live Audius Catalog**: Full-length streaming of trending and searchable independent music with TTL caching and retry resilience.
- **Mainstream Search & Optional YouTube Full Playback**: Searches iTunes (30-second previews) alongside Audius (deduplicated, prioritizing full tracks). Paste a free YouTube Data API v3 key in Settings to play mainstream tracks in full via an embedded YouTube player with persistent match caching and automatic preview fallback.
- **Native Continuous Player**: Media3 ExoPlayer with audio focus, live equalizer indicator, scrub-safe seek bar, true Fisher-Yates shuffle history, 3-state repeat (`Off` / `All` / `One`), Up Next queue sheet, and Liked Songs collection.
