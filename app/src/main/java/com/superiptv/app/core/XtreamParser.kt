package com.superiptv.app.core

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

/** Parsers for Xtream Codes `player_api.php` responses. Pure JVM (org.json). */
object XtreamParser {

    private fun JSONObject.str(key: String): String {
        if (!has(key) || isNull(key)) return ""
        val v = opt(key) ?: return ""
        val s = when (v) {
            is String -> v
            is Number, is Boolean -> v.toString()
            else -> return ""
        }
        val t = s.trim()
        return if (t.equals("null", ignoreCase = true)) "" else t
    }

    private fun JSONObject.strAny(vararg keys: String): String {
        for (k in keys) {
            val v = str(k)
            if (v.isNotEmpty()) return v
        }
        return ""
    }

    private fun JSONObject.intVal(key: String): Int {
        if (!has(key) || isNull(key)) return 0
        return when (val v = opt(key)) {
            is Number -> v.toInt()
            is String -> v.trim().toIntOrNull() ?: 0
            else -> 0
        }
    }

    private fun epochSecondsToMs(raw: String): Long {
        val secs = raw.trim().toLongOrNull() ?: return 0
        return if (secs > 0) secs * 1000 else 0
    }

    /** Returns null when the server did not authenticate the user. */
    fun parseAuth(root: JSONObject): XtreamAuth? {
        val user = root.optJSONObject("user_info") ?: return null
        val auth = when (val v = user.opt("auth")) {
            is Boolean -> if (v) 1 else 0
            is Number -> v.toInt()
            else -> user.str("auth").toIntOrNull() ?: 0
        }
        if (auth != 1) return null
        val formats = ArrayList<String>()
        user.optJSONArray("allowed_output_formats")?.let { arr ->
            for (i in 0 until arr.length()) {
                val f = arr.optString(i, "").trim().lowercase(Locale.ROOT)
                if (f.isNotEmpty()) formats.add(f)
            }
        }
        return XtreamAuth(
            username = user.str("username"),
            status = user.str("status").ifEmpty { "Active" },
            expiresAt = epochSecondsToMs(user.str("exp_date")),
            maxConnections = user.intVal("max_connections"),
            activeConnections = user.intVal("active_cons"),
            allowedFormats = formats.distinct(),
        )
    }

    fun parseErrorMessage(root: JSONObject): String {
        val top = root.str("message")
        if (top.isNotEmpty()) return top
        val user = root.optJSONObject("user_info")
        return user?.str("message") ?: ""
    }

    fun parseCategories(array: JSONArray, kind: CategoryKind): List<ParsedCategory> {
        val out = ArrayList<ParsedCategory>(array.length())
        val seen = HashSet<String>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val id = o.str("category_id").ifEmpty { o.str("id") }
            if (id.isEmpty() || !seen.add(id)) continue
            val name = o.str("category_name").ifEmpty { o.str("name") }.ifEmpty { "Categoría $id" }
            out.add(ParsedCategory(kind = kind, remoteId = id, name = name, sortOrder = out.size))
        }
        return out
    }

    fun parseLiveStreams(array: JSONArray): List<ParsedMedia> {
        val out = ArrayList<ParsedMedia>(array.length())
        val seen = HashSet<String>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val id = o.strAny("stream_id", "id")
            if (id.isEmpty() || !seen.add(id)) continue
            parseLiveStream(o, i)?.let { out.add(it) }
        }
        return out
    }

    /** Parses a single element of `get_live_streams` (used by the streaming array reader). */
    fun parseLiveStream(o: JSONObject, index: Int = 0): ParsedMedia? {
        val id = o.strAny("stream_id", "id")
        if (id.isEmpty()) return null
        val num = o.intVal("num")
        val direct = o.str("direct_source")
        return ParsedMedia(
            kind = MediaKind.LIVE,
            remoteId = id,
            streamId = id,
            categoryKind = CategoryKind.LIVE,
            categoryRemoteId = o.str("category_id"),
            name = o.str("name").ifEmpty { "Canal $id" },
            logo = o.strAny("stream_icon", "icon"),
            epgId = o.strAny("epg_channel_id", "epg_id").uppercase(Locale.ROOT),
            streamUrl = direct,
            addedAt = epochSecondsToMs(o.str("added")),
            sortOrder = index,
            channelNumber = if (num > 0) num else index + 1,
        )
    }

    fun parseVodStreams(array: JSONArray): List<ParsedMedia> {
        val out = ArrayList<ParsedMedia>(array.length())
        val seen = HashSet<String>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val id = o.strAny("stream_id", "id")
            if (id.isEmpty() || !seen.add(id)) continue
            parseVodStream(o, i)?.let { out.add(it) }
        }
        return out
    }

    /** Parses a single element of `get_vod_streams` (used by the streaming array reader). */
    fun parseVodStream(o: JSONObject, index: Int = 0): ParsedMedia? {
        val id = o.strAny("stream_id", "id")
        if (id.isEmpty()) return null
        val info = o.optJSONObject("info")
        val ext = o.str("container_extension").ifEmpty { info?.str("container_extension") ?: "" }.ifEmpty { "mp4" }
        val duration = parseDurationField(o, info)
        val plot = o.str("plot").ifEmpty { info?.str("plot") ?: "" }
        return ParsedMedia(
            kind = MediaKind.MOVIE,
            remoteId = id,
            streamId = id,
            categoryKind = CategoryKind.VOD,
            categoryRemoteId = o.str("category_id"),
            name = o.str("name").ifEmpty { "Película $id" }.take(300),
            logo = o.strAny("stream_icon", "movie_image", "cover").ifEmpty { info?.str("movie_image") ?: "" },
            streamExt = ext,
            streamUrl = o.str("direct_source"),
            rating = o.str("rating").ifEmpty { info?.str("rating") ?: "" },
            year = o.str("year").ifEmpty { Fmt.parseYear(o.strAny("releaseDate", "release_date", "releasedate")) }
                .ifEmpty { Fmt.parseYear(info?.strAny("releaseDate", "release_date", "releasedate") ?: "") },
            plot = plot.take(4000),
            genre = o.str("genre").ifEmpty { info?.str("genre") ?: "" }.take(300),
            durationSec = duration,
            addedAt = epochSecondsToMs(o.str("added")),
            sortOrder = index,
        )
    }

    private fun parseDurationField(o: JSONObject, info: JSONObject?): Int {
        val secs = o.intVal("duration_secs").let { if (it > 0) it else info?.intVal("duration_secs") ?: 0 }
        if (secs > 0) return secs
        val text = o.str("duration").ifEmpty { info?.str("duration") ?: "" }
        return Fmt.parseDurationSeconds(text)
    }

    fun parseSeries(array: JSONArray): List<ParsedMedia> {
        val out = ArrayList<ParsedMedia>(array.length())
        val seen = HashSet<String>()
        for (i in 0 until array.length()) {
            val o = array.optJSONObject(i) ?: continue
            val id = o.strAny("series_id", "id")
            if (id.isEmpty() || !seen.add(id)) continue
            parseSeriesItem(o, i)?.let { out.add(it) }
        }
        return out
    }

    /** Parses a single element of `get_series` (used by the streaming array reader). */
    fun parseSeriesItem(o: JSONObject, index: Int = 0): ParsedMedia? {
        val id = o.strAny("series_id", "id")
        if (id.isEmpty()) return null
        val release = o.strAny("releaseDate", "release_date", "releasedate")
        return ParsedMedia(
            kind = MediaKind.SERIES,
            remoteId = id,
            categoryKind = CategoryKind.SERIES,
            categoryRemoteId = o.str("category_id"),
            name = o.str("name").ifEmpty { "Serie $id" }.take(300),
            logo = o.strAny("cover", "stream_icon", "movie_image"),
            rating = o.str("rating"),
            year = o.str("year").ifEmpty { Fmt.parseYear(release) },
            plot = o.str("plot").take(4000),
            genre = o.str("genre").take(300),
            addedAt = epochSecondsToMs(o.str("added")),
            sortOrder = index,
        )
    }

    /**
     * Parses `get_series_info`. Episode identity is `seriesId:s{season}e{episode}:{episodeId}` so it
     * stays stable if the provider reorders episodes.
     */
    fun parseSeriesInfo(root: JSONObject, seriesRemoteId: String, coverFallback: String = ""): SeriesInfoResult {
        val seasons = ArrayList<SeasonMeta>()
        root.optJSONArray("seasons")?.let { arr ->
            for (i in 0 until arr.length()) {
                val s = arr.optJSONObject(i) ?: continue
                val n = s.intVal("season_number")
                if (n > 0) {
                    seasons.add(SeasonMeta(n, s.str("name"), s.strAny("cover", "cover_big")))
                }
            }
        }
        seasons.sortBy { it.number }

        val episodes = ArrayList<ParsedMedia>()
        val rootInfo = root.optJSONObject("info")
        val episodesObj = root.optJSONObject("episodes")
        if (episodesObj != null) {
            var order = 0
            val keys = episodesObj.keys().asSequence().toList().sortedBy { it.toIntOrNull() ?: Int.MAX_VALUE }
            for (key in keys) {
                val arr = episodesObj.optJSONArray(key) ?: continue
                val keySeason = key.toIntOrNull() ?: 0
                for (i in 0 until arr.length()) {
                    val ep = arr.optJSONObject(i) ?: continue
                    val info = ep.optJSONObject("info")
                    val seasonNum = ep.intVal("season").let { if (it > 0) it else keySeason }
                    val epNum = ep.intVal("episode_num").let { if (it > 0) it else i + 1 }
                    val epId = ep.strAny("id", "stream_id")
                    if (epId.isEmpty()) continue
                    val ext = ep.str("container_extension").ifEmpty { info?.str("container_extension") ?: "" }.ifEmpty { "mp4" }
                    val duration = info?.intVal("duration_secs")?.takeIf { it > 0 }
                        ?: Fmt.parseDurationSeconds(info?.str("duration") ?: ep.str("duration"))
                    val title = ep.str("title").ifEmpty { "Episodio $epNum" }
                    val plot = (info?.str("plot") ?: "").ifEmpty { ep.str("plot") }
                    val release = info?.strAny("releaseDate", "release_date", "releasedate", "air_date") ?: ""
                    val logo = (info?.strAny("movie_image", "cover", "thumbnail") ?: "").ifEmpty { coverFallback }
                    val rating = (info?.str("rating") ?: "").ifEmpty { ep.str("rating") }
                    episodes.add(
                        ParsedMedia(
                            kind = MediaKind.EPISODE,
                            remoteId = "$seriesRemoteId:s$seasonNum:e$epNum:$epId",
                            streamId = epId,
                            categoryKind = CategoryKind.SERIES,
                            categoryRemoteId = "",
                            name = title,
                            logo = logo,
                            epgId = "",
                            streamExt = ext,
                            streamUrl = ep.strAny("direct_source"),
                            rating = rating,
                            year = Fmt.parseYear(release),
                            plot = plot,
                            genre = rootInfo?.str("genre") ?: root.str("genre"),
                            durationSec = duration,
                            seriesRemoteId = seriesRemoteId,
                            season = seasonNum,
                            episode = epNum,
                            addedAt = epochSecondsToMs(ep.str("added")),
                            sortOrder = order++,
                        )
                    )
                }
            }
        }
        episodes.sortWith(compareBy<ParsedMedia>({ it.season }, { it.episode }, { it.sortOrder }))
        return SeriesInfoResult(episodes, seasons)
    }

    /** Parses `get_vod_info` for richer movie metadata (plot, genre, duration...). */
    fun parseVodInfo(root: JSONObject): MediaMetaPatch? {
        val info = root.optJSONObject("info") ?: root
        val movie = root.optJSONObject("movie_data")
        val duration = info.intVal("duration_secs").takeIf { it > 0 }
            ?: Fmt.parseDurationSeconds(info.str("duration"))
        return MediaMetaPatch(
            plot = info.str("plot").ifEmpty { info.str("description") },
            genre = info.str("genre"),
            durationSec = duration,
            year = info.str("year").ifEmpty { Fmt.parseYear(info.strAny("releaseDate", "release_date", "releasedate")) },
            rating = info.str("rating"),
            logo = info.strAny("movie_image", "cover_big").ifEmpty { movie?.str("stream_icon") ?: "" },
        )
    }
}
