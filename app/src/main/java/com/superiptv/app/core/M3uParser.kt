package com.superiptv.app.core

import java.io.BufferedReader
import java.net.URLDecoder
import java.util.Locale

/**
 * Streaming, allocation-conscious M3U / M3U8 extended playlist parser.
 *
 * Supports: #EXTM3U header attributes (url-tvg / x-tvg-url), #EXTINF attributes with quoted values
 * (including commas), #EXTGRP, #EXTVLCOPT (user-agent / referrer), Kodi-style `url|Header=Value`
 * pipe headers and classification of live, movie and series-episode entries by URL path.
 *
 * [parseStreaming] hands each entry to a callback as soon as it is parsed, keeping memory flat
 * even for multi-hundred-MB playlists with millions of entries.
 */
class M3uParser {

    private class Pending {
        var title: String = ""
        var attrs: Map<String, String> = emptyMap()
        var overrideGroup: String? = null
        var userAgent: String = ""
        var referrer: String = ""
    }

    /** In-memory convenience API (kept for tests and small playlists). */
    fun parse(reader: BufferedReader): ParsedPlaylist {
        val categories = LinkedHashMap<String, ParsedCategory>()
        val media = ArrayList<ParsedMedia>(512)
        var epgUrl = ""
        parseStreaming(
            reader = reader,
            onEntry = { m ->
                media.add(m)
                val group = m.categoryRemoteId.ifEmpty { "Sin categoría" }
                val key = m.categoryKind.name + "\u0000" + group
                if (key !in categories) {
                    categories[key] = ParsedCategory(
                        kind = m.categoryKind,
                        remoteId = group,
                        name = group,
                        sortOrder = categories.size,
                    )
                }
            },
            onEpgUrl = { epgUrl = it },
        )
        return ParsedPlaylist(categories.values.toList(), media, epgUrl)
    }

    /**
     * Parses [reader] without retaining entries. Returns the number of entries emitted.
     * [onEpgUrl] is called once if the #EXTM3U header advertises url-tvg / x-tvg-url.
     */
    fun parseStreaming(
        reader: BufferedReader,
        onEntry: (ParsedMedia) -> Unit,
        onEpgUrl: (String) -> Unit = {},
    ): Int {
        val pending = Pending()
        val occurrences = HashMap<String, Int>()
        var hasPending = false
        var headerChecked = false
        var nextGroup: String? = null
        var liveSeq = 0
        var entryIndex = 0
        var lineNo = 0

        while (true) {
            var line = reader.readLine() ?: break
            lineNo++
            if (lineNo == 1 && line.startsWith("\uFEFF")) line = line.substring(1)
            line = line.trim()
            if (line.isEmpty()) continue

            if (!headerChecked) {
                headerChecked = true
                if (line.startsWith("#EXTM3U", ignoreCase = true)) {
                    val attrs = parseAttributes(line.substring(7))
                    val epgUrl = (attrs["url-tvg"] ?: attrs["x-tvg-url"] ?: attrs["tvg-url"] ?: "")
                        .substringBefore(',')
                        .trim()
                    if (epgUrl.isNotEmpty()) onEpgUrl(epgUrl)
                    continue
                }
            }

            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> {
                    parseExtInf(line.substringAfter(':').trim(), pending)
                    pending.userAgent = ""
                    pending.referrer = ""
                    hasPending = true
                }
                line.startsWith("#EXTGRP:", ignoreCase = true) -> {
                    val g = line.substringAfter(':').trim()
                    if (g.isNotEmpty()) {
                        if (hasPending) pending.overrideGroup = g else nextGroup = g
                    }
                }
                line.startsWith("#EXTVLCOPT:", ignoreCase = true) -> {
                    val opt = line.substringAfter(':').trim()
                    val eq = opt.indexOf('=')
                    if (eq > 0) {
                        val key = opt.substring(0, eq).trim().lowercase(Locale.ROOT)
                        val value = opt.substring(eq + 1).trim()
                        when (key) {
                            "http-user-agent" -> pending.userAgent = value
                            "http-referrer", "http-referer" -> pending.referrer = value
                        }
                    }
                }
                line.startsWith("#") -> Unit // directives (#KODIPROP, #PLAYLIST, comments, HLS tags)
                else -> {
                    val (url, pipeHeaders) = splitPipeHeaders(line)
                    if (url.isBlank()) {
                        hasPending = false
                        continue
                    }
                    val kind = classifyUrl(url)
                    val categoryKind = CategoryKind.fromMedia(kind)
                    val attrs = if (hasPending) pending.attrs else emptyMap()
                    var name = if (hasPending) pending.title else ""
                    if (name.isBlank()) name = (attrs["tvg-name"] ?: "").trim()
                    if (name.isBlank()) name = fileNameFromUrl(url)
                    if (name.isBlank()) name = "Sin nombre"
                    val groupRaw = (pending.overrideGroup ?: attrs["group-title"] ?: nextGroup ?: "").trim()
                    nextGroup = null
                    val group = groupRaw.ifEmpty { "Sin categoría" }

                    // Prefer the XMLTV id as stable identity so channels keep favorites if their
                    // display name gains/loses suffixes such as "HD". Fall back to the name.
                    val rawTvgId = (attrs["tvg-id"] ?: "").trim()
                    val identity = rawTvgId.lowercase(Locale.ROOT).ifEmpty { name.lowercase(Locale.ROOT) }
                    val occurrenceKey = "${kind.name}\u0000$group\u0000$identity"
                    val occurrence = occurrences.getOrDefault(occurrenceKey, 0)
                    occurrences[occurrenceKey] = occurrence + 1
                    val remoteId = stableId(kind.name, group, identity, occurrence.toString())
                    val epgId = rawTvgId.uppercase(Locale.ROOT)
                    val logo = (attrs["tvg-logo"] ?: attrs["logo"] ?: "").trim()
                    val chno = attrs["tvg-chno"]?.trim()?.toIntOrNull()
                    val ua = pending.userAgent.ifEmpty { pipeHeaders["user-agent"] ?: pipeHeaders["http-user-agent"] ?: "" }
                    val ref = pending.referrer.ifEmpty { pipeHeaders["referer"] ?: pipeHeaders["referrer"] ?: pipeHeaders["http-referrer"] ?: "" }
                    val ext = extensionOf(url)
                    val channelNumber = if (kind == MediaKind.LIVE) {
                        liveSeq++
                        if (chno != null && chno > 0) chno else liveSeq
                    } else 0
                    val entry = ParsedMedia(
                        kind = kind,
                        remoteId = remoteId,
                        categoryKind = categoryKind,
                        categoryRemoteId = group,
                        name = name.take(300),
                        logo = logo,
                        epgId = epgId,
                        streamExt = ext,
                        streamUrl = url,
                        userAgent = ua,
                        referrer = ref,
                        sortOrder = entryIndex++,
                        channelNumber = channelNumber,
                    )
                    onEntry(entry)
                    hasPending = false
                    pending.title = ""
                    pending.attrs = emptyMap()
                    pending.overrideGroup = null
                    pending.userAgent = ""
                    pending.referrer = ""
                }
            }
        }
        return entryIndex
    }

    private fun parseExtInf(content: String, out: Pending) {
        var inQuote = false
        var commaIdx = -1
        for (i in content.indices) {
            val c = content[i]
            if (c == '"') inQuote = !inQuote
            else if (c == ',' && !inQuote) {
                commaIdx = i
                break
            }
        }
        val head = if (commaIdx >= 0) content.substring(0, commaIdx) else content
        val title = if (commaIdx >= 0) content.substring(commaIdx + 1).trim() else ""
        var idx = 0
        while (idx < head.length && !head[idx].isWhitespace()) idx++
        val attrsPart = if (idx < head.length) head.substring(idx) else ""
        out.title = title
        out.attrs = parseAttributes(attrsPart)
    }

    companion object {
        private val attrRegex = Regex("""([A-Za-z0-9_-]+)\s*=\s*(?:"([^"]*)"|'([^']*)'|([^\s,]+))""")
        private val vodExts = setOf("mp4", "mkv", "avi", "mov", "webm", "m4v", "wmv", "flv", "mpg", "mpeg", "ogv", "3gp")

        fun parseAttributes(text: String): Map<String, String> {
            if (text.isBlank()) return emptyMap()
            val map = HashMap<String, String>(8)
            for (m in attrRegex.findAll(text)) {
                val key = m.groupValues[1].lowercase(Locale.ROOT)
                val value = m.groups[2]?.value ?: m.groups[3]?.value ?: m.groups[4]?.value ?: ""
                if (key.isNotEmpty()) map[key] = unescape(value)
            }
            return map
        }

        private fun unescape(v: String): String = v.replace("\\\"", "\"").replace("\\'", "'")

        private fun extensionOf(url: String): String {
            val path = url.substringBefore('?').substringBefore('#')
            val fileName = path.substringAfterLast('/')
            val dot = fileName.lastIndexOf('.')
            if (dot <= 0 || dot == fileName.length - 1) return ""
            return fileName.substring(dot + 1).lowercase(Locale.ROOT).take(8)
        }

        private fun isMovieUrl(url: String): Boolean = extensionOf(url) in vodExts

        /**
         * Classifies a playlist entry:
         *  - `/series/` paths are series episodes (not movies, even if the URL ends in .mp4/.mkv)
         *  - `/movie/` paths or VOD file extensions are movies
         *  - everything else is a live channel
         */
        fun classifyUrl(url: String): MediaKind {
            val path = url.substringBefore('?').substringBefore('#').lowercase(Locale.ROOT)
            if (path.contains("/series/")) return MediaKind.EPISODE
            if (path.contains("/movie/") || isMovieUrl(url)) return MediaKind.MOVIE
            return MediaKind.LIVE
        }

        private fun fileNameFromUrl(url: String): String {
            val path = url.substringBefore('?').substringBefore('#')
            val raw = path.substringAfterLast('/').substringBeforeLast('.')
            return try {
                URLDecoder.decode(raw, "UTF-8").replace('_', ' ').trim()
            } catch (_: Exception) {
                raw
            }
        }

        /** Splits Kodi-style "http://url|User-Agent=x&Referer=y" into clean URL + headers. */
        fun splitPipeHeaders(raw: String): Pair<String, Map<String, String>> {
            val pipe = raw.indexOf('|')
            if (pipe <= 0) return raw.trim() to emptyMap()
            val url = raw.substring(0, pipe).trim()
            val rest = raw.substring(pipe + 1)
            val r = rest.trimStart()
            if (r.startsWith("http://", true) || r.startsWith("https://", true) || r.startsWith("rtsp://", true) ||
                r.startsWith("rtmp://", true) || r.startsWith("udp://", true) || r.startsWith("rtp://", true)
            ) {
                return raw.trim() to emptyMap() // not headers, another URL glued on the same line
            }
            val headers = HashMap<String, String>(4)
            for (part in rest.split('&', '|')) {
                val eq = part.indexOf('=')
                if (eq <= 0) continue
                val key = decodeHeader(part.substring(0, eq).trim().lowercase(Locale.ROOT))
                val value = decodeHeader(part.substring(eq + 1).trim())
                if (key.isNotEmpty()) headers[key] = value
            }
            return url to headers
        }

        private fun decodeHeader(v: String): String = try {
            URLDecoder.decode(v, "UTF-8")
        } catch (_: Exception) {
            v
        }

        /** FNV-1a 64-bit stable identifier, rendered as 16 hex chars. */
        fun stableId(vararg parts: String): String {
            var hash = -0x340d631b7bdddcdbL // 0xcbf29ce484222325
            val prime = 0x100000001b3L
            for (part in parts) {
                for (ch in part) {
                    hash = hash xor ch.code.toLong()
                    hash *= prime
                }
                hash = hash xor 0x1fL
                hash *= prime
            }
            return java.lang.Long.toHexString(hash)
        }
    }
}
