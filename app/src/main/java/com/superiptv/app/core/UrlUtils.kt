package com.superiptv.app.core

import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull

/** URL normalization and stream/API URL construction for Xtream Codes and M3U providers. */
object UrlUtils {
    private val apiEndpoints = setOf(
        "player_api.php", "get.php", "xmltv.php", "panel_api.php", "enigma2.php"
    )

    /**
     * Accepts what users usually paste ("host:8080", "http://host:8080/player_api.php?username=...")
     * and returns the server base URL without trailing slash or API file.
     */
    fun normalizeServerUrl(raw: String): String {
        var s = raw.trim()
        if (s.isEmpty()) return ""
        if (!s.startsWith("http://", true) && !s.startsWith("https://", true)) s = "http://$s"
        val parsed = s.toHttpUrlOrNull() ?: return s.trimEnd('/')
        val segs = parsed.pathSegments.filter { it.isNotEmpty() }.toMutableList()
        while (segs.isNotEmpty() && segs.last().lowercase() in apiEndpoints) {
            segs.removeAt(segs.size - 1)
        }
        val builder = parsed.newBuilder().query(null).fragment(null)
        if (segs.isEmpty()) builder.encodedPath("/")
        else builder.encodedPath("/" + segs.joinToString("/") { it })
        return builder.build().toString().trimEnd('/')
    }

    fun isValidHttpUrl(raw: String): Boolean {
        val s = raw.trim().let { if (it.startsWith("http://", true) || it.startsWith("https://", true)) it else "http://$it" }
        val u = s.toHttpUrlOrNull() ?: return false
        return !u.host.isBlank()
    }

    private fun baseBuilder(base: String): HttpUrl.Builder? =
        normalizeServerUrl(base).toHttpUrlOrNull()?.newBuilder()

    fun buildApiUrl(base: String, username: String, password: String, action: String? = null): String? {
        val b = baseBuilder(base) ?: return null
        b.addPathSegment("player_api.php")
            .addQueryParameter("username", username)
            .addQueryParameter("password", password)
        if (!action.isNullOrBlank()) b.addQueryParameter("action", action)
        return b.build().toString()
    }

    fun buildStreamUrl(
        base: String,
        username: String,
        password: String,
        typePath: String,
        streamId: String,
        ext: String,
    ): String? {
        if (streamId.isBlank()) return null
        val b = baseBuilder(base) ?: return null
        val safeExt = ext.trim().trimStart('.').ifBlank { "mp4" }
        b.addPathSegment(typePath)
            .addPathSegment(username)
            .addPathSegment(password)
            .addPathSegment("$streamId.$safeExt")
        return b.build().toString()
    }

    fun buildXmltvUrl(provider: Provider): String? {
        if (provider.epgUrl.isNotBlank()) return provider.epgUrl.trim()
        if (!provider.isXtream) return null
        val b = baseBuilder(provider.url) ?: return null
        b.addPathSegment("xmltv.php")
            .addQueryParameter("username", provider.username)
            .addQueryParameter("password", provider.password)
        return b.build().toString()
    }

    fun buildSeriesInfoUrl(provider: Provider, seriesId: String): String? =
        buildApiUrl(provider.url, provider.username, provider.password, "get_series_info")
            ?.let { appendQuery(it, "series_id", seriesId) }

    fun buildVodInfoUrl(provider: Provider, vodId: String): String? =
        buildApiUrl(provider.url, provider.username, provider.password, "get_vod_info")
            ?.let { appendQuery(it, "vod_id", vodId) }

    private fun appendQuery(url: String, key: String, value: String): String? {
        val u = url.toHttpUrlOrNull() ?: return null
        return u.newBuilder().addQueryParameter(key, value).build().toString()
    }

    private fun allowedExts(provider: Provider): List<String> =
        provider.allowedFormats.split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }.distinct()

    /** Sources to try for a live channel, in preference order (with automatic fallback). */
    fun buildLiveSources(provider: Provider, media: MediaItem): List<StreamSource> {
        if (media.streamUrl.isNotBlank()) {
            return listOf(StreamSource(media.streamUrl.trim(), media.userAgent, media.referrer))
        }
        if (provider.type != ProviderType.XTREAM) return emptyList()
        val primary = provider.streamFormat.trim().lowercase().ifBlank { "m3u8" }
        val allowed = allowedExts(provider)
        val exts = mutableListOf(primary)
        if (primary == "m3u8") {
            if (allowed.isEmpty() || "ts" in allowed) exts.add("ts")
        } else if ("m3u8" in allowed && primary != "m3u8") {
            exts.add("m3u8")
        }
        return exts.distinct().mapNotNull { ext ->
            buildStreamUrl(provider.url, provider.username, provider.password, "live", media.streamId, ext)
                ?.let { StreamSource(it, media.userAgent, media.referrer) }
        }
    }

    fun buildVodSource(provider: Provider, media: MediaItem): StreamSource? {
        if (media.streamUrl.isNotBlank()) {
            return StreamSource(media.streamUrl.trim(), media.userAgent, media.referrer)
        }
        if (provider.type != ProviderType.XTREAM) return null
        val typePath = if (media.kind == MediaKind.EPISODE) "series" else "movie"
        val ext = media.streamExt.ifBlank { "mp4" }.trim().trimStart('.')
        return buildStreamUrl(provider.url, provider.username, provider.password, typePath, media.streamId, ext)
            ?.let { StreamSource(it, media.userAgent, media.referrer) }
    }

    /** Chooses the preferred Xtream live output format from the server's allowed formats. */
    fun chooseXtreamFormat(allowedFormats: List<String>): String {
        val normalized = allowedFormats.map { it.trim().lowercase() }
        return when {
            "m3u8" in normalized -> "m3u8"
            "ts" in normalized -> "ts"
            normalized.isNotEmpty() -> normalized.first()
            else -> "ts"
        }
    }
}
