package com.superiptv.app.core

enum class ProviderType { M3U_URL, XTREAM, M3U_FILE }

enum class MediaKind { LIVE, MOVIE, SERIES, EPISODE }

enum class CategoryKind { LIVE, VOD, SERIES;
    companion object {
        fun fromMedia(kind: MediaKind): CategoryKind = when (kind) {
            MediaKind.LIVE -> LIVE
            MediaKind.MOVIE -> VOD
            MediaKind.SERIES, MediaKind.EPISODE -> SERIES
        }
    }
}

/**
 * A configured playlist / provider. [password] is kept in plain text only in memory while the
 * provider is in use; SQLite stores it encrypted with an Android Keystore key.
 */
data class Provider(
    val id: Long = 0,
    val name: String,
    val type: ProviderType,
    val url: String,
    val username: String = "",
    val password: String = "",
    val epgUrl: String = "",
    val userAgent: String = "",
    val createdAt: Long = System.currentTimeMillis(),
    val lastRefresh: Long = 0,
    val status: String = "",
    val statusMessage: String = "",
    val expiresAt: Long = 0,
    val maxConnections: Int = 0,
    val activeConnections: Int = 0,
    val streamFormat: String = "m3u8",
    val allowedFormats: String = "m3u8,ts",
    val liveCount: Int = 0,
    val movieCount: Int = 0,
    val seriesCount: Int = 0,
) {
    val isXtream: Boolean get() = type == ProviderType.XTREAM
    val isFile: Boolean get() = type == ProviderType.M3U_FILE
    val hasEpgUrl: Boolean get() = epgUrl.isNotBlank() || isXtream
}

data class Category(
    val id: Long,
    val providerId: Long,
    val kind: CategoryKind,
    val remoteId: String,
    val name: String,
    val sortOrder: Int = 0,
    val hidden: Boolean = false,
    val count: Int = 0,
)

data class MediaItem(
    val id: Long,
    val providerId: Long,
    val kind: MediaKind,
    val remoteId: String,
    val categoryId: Long,
    val name: String,
    val logo: String = "",
    val epgId: String = "",
    val favorite: Boolean = false,
    val streamId: String = "",
    val streamExt: String = "",
    val streamUrl: String = "",
    val userAgent: String = "",
    val referrer: String = "",
    val rating: String = "",
    val year: String = "",
    val plot: String = "",
    val genre: String = "",
    val durationSec: Int = 0,
    val seriesRemoteId: String = "",
    val season: Int = 0,
    val episode: Int = 0,
    val addedAt: Long = 0,
    val sortOrder: Int = 0,
    val channelNumber: Int = 0,
) {
    val isLive: Boolean get() = kind == MediaKind.LIVE
    val isEpisode: Boolean get() = kind == MediaKind.EPISODE
}

data class EpgProgram(
    val epgId: String,
    val start: Long,
    val end: Long,
    val title: String,
    val desc: String = "",
    val category: String = "",
) {
    fun progress(now: Long): Float {
        val span = end - start
        if (span <= 0) return 0f
        return ((now - start).toFloat() / span).coerceIn(0f, 1f)
    }
}

data class EpgNowNext(val now: EpgProgram? = null, val next: EpgProgram? = null)

data class RefreshState(
    val providerId: Long,
    val active: Boolean = false,
    val stage: String = "",
    val note: String = "",
    val error: String = "",
)

data class HistoryEntry(
    val mediaId: Long,
    val positionMs: Long,
    val durationMs: Long,
    val lastWatched: Long,
)

data class StreamSource(
    val url: String,
    val userAgent: String = "",
    val referrer: String = "",
)

// ---------- Parser output (pure data, independent from Android) ----------

data class ParsedCategory(
    val kind: CategoryKind,
    val remoteId: String,
    val name: String,
    val sortOrder: Int = 0,
)

data class ParsedMedia(
    val kind: MediaKind,
    val remoteId: String,
    val streamId: String = "",
    val categoryKind: CategoryKind = CategoryKind.fromMedia(kind),
    val categoryRemoteId: String = "",
    val name: String,
    val logo: String = "",
    val epgId: String = "",
    val streamExt: String = "",
    val streamUrl: String = "",
    val userAgent: String = "",
    val referrer: String = "",
    val rating: String = "",
    val year: String = "",
    val plot: String = "",
    val genre: String = "",
    val durationSec: Int = 0,
    val seriesRemoteId: String = "",
    val season: Int = 0,
    val episode: Int = 0,
    val addedAt: Long = 0,
    val sortOrder: Int = 0,
    val channelNumber: Int = 0,
)

data class ParsedPlaylist(
    val categories: List<ParsedCategory>,
    val media: List<ParsedMedia>,
    val epgUrl: String = "",
)

data class XtreamAuth(
    val username: String,
    val status: String,
    val expiresAt: Long,
    val maxConnections: Int,
    val activeConnections: Int,
    val allowedFormats: List<String>,
)

data class SeasonMeta(val number: Int, val name: String = "", val cover: String = "")

data class SeriesInfoResult(
    val episodes: List<ParsedMedia>,
    val seasons: List<SeasonMeta> = emptyList(),
)

data class MediaMetaPatch(
    val plot: String = "",
    val genre: String = "",
    val durationSec: Int = 0,
    val year: String = "",
    val rating: String = "",
    val logo: String = "",
)
