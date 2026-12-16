package com.superiptv.app.data

import android.content.ContentValues
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import com.superiptv.app.core.Category
import com.superiptv.app.core.CategoryKind
import com.superiptv.app.core.EpgNowNext
import com.superiptv.app.core.EpgProgram
import com.superiptv.app.core.Fmt
import com.superiptv.app.core.HistoryEntry
import com.superiptv.app.core.MediaItem
import com.superiptv.app.core.MediaKind
import com.superiptv.app.core.MediaMetaPatch
import com.superiptv.app.core.ParsedMedia
import com.superiptv.app.core.ParsedPlaylist
import com.superiptv.app.core.Provider
import com.superiptv.app.core.ProviderType
import com.superiptv.app.core.XtreamAuth
import com.superiptv.app.core.XmltvParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.InputStream
import java.util.Locale

data class LiveCounts(val total: Int, val favorites: Int, val recent: Int)

/**
 * All SQLite access lives here. Every public method is a suspend function running on
 * Dispatchers.IO. Prepared statements and sync tokens keep playlist refreshes fast while
 * preserving local IDs (favorites, resume positions) across refreshes.
 */
class IptvRepository(private val helper: AppDatabase) {

    private val db: SQLiteDatabase get() = helper.writableDatabase
    private val syncSequence = java.util.concurrent.atomic.AtomicInteger(0)

    // ---------------------------------------------------------------- providers

    private val providerSelect = """
        SELECT p.id, p.name, p.type, p.url, p.username, p.password, p.epg_url, p.user_agent,
               p.created_at, p.last_refresh, p.status, p.status_message, p.expires_at,
               p.max_connections, p.active_connections, p.stream_format, p.allowed_formats,
               (SELECT COUNT(*) FROM media m WHERE m.provider_id = p.id AND m.kind = 'LIVE'),
               (SELECT COUNT(*) FROM media m WHERE m.provider_id = p.id AND m.kind = 'MOVIE'),
               (SELECT COUNT(*) FROM media m WHERE m.provider_id = p.id AND m.kind = 'SERIES')
        FROM providers p
    """.trimIndent()

    private fun Cursor.toProvider(): Provider = Provider(
        id = getLong(0),
        name = getString(1).orEmpty(),
        type = try {
            ProviderType.valueOf(getString(2))
        } catch (_: Exception) {
            ProviderType.M3U_URL
        },
        url = getString(3).orEmpty(),
        username = getString(4).orEmpty(),
        password = Crypto.decrypt(getString(5).orEmpty()),
        epgUrl = getString(6).orEmpty(),
        userAgent = getString(7).orEmpty(),
        createdAt = getLong(8),
        lastRefresh = getLong(9),
        status = getString(10).orEmpty(),
        statusMessage = getString(11).orEmpty(),
        expiresAt = getLong(12),
        maxConnections = getInt(13),
        activeConnections = getInt(14),
        streamFormat = getString(15).orEmpty().ifEmpty { "m3u8" },
        allowedFormats = getString(16).orEmpty().ifEmpty { "m3u8,ts" },
        liveCount = getInt(17),
        movieCount = getInt(18),
        seriesCount = getInt(19),
    )

    suspend fun getProviders(): List<Provider> = withContext(Dispatchers.IO) {
        val out = ArrayList<Provider>()
        db.rawQuery("$providerSelect ORDER BY p.created_at ASC, p.id ASC", null).use { c ->
            while (c.moveToNext()) out.add(c.toProvider())
        }
        out
    }

    suspend fun getProvider(id: Long): Provider? = withContext(Dispatchers.IO) {
        db.rawQuery("$providerSelect WHERE p.id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) c.toProvider() else null
        }
    }

    suspend fun insertProvider(provider: Provider): Long = withContext(Dispatchers.IO) {
        val cv = ContentValues()
        cv.put("name", provider.name)
        cv.put("type", provider.type.name)
        cv.put("url", provider.url)
        cv.put("username", provider.username)
        cv.put("password", Crypto.encrypt(provider.password))
        cv.put("epg_url", provider.epgUrl)
        cv.put("user_agent", provider.userAgent)
        cv.put("created_at", provider.createdAt)
        cv.put("last_refresh", 0L)
        cv.put("status", "")
        cv.put("status_message", "")
        cv.put("stream_format", provider.streamFormat)
        cv.put("allowed_formats", provider.allowedFormats)
        db.insertOrThrow("providers", null, cv)
    }

    /** Updates configuration. [newPassword] null keeps the stored password. */
    suspend fun updateProviderConfig(
        id: Long,
        name: String,
        type: ProviderType,
        url: String,
        username: String,
        newPassword: String?,
        epgUrl: String,
        userAgent: String,
    ): Unit = withContext(Dispatchers.IO) {
        val cv = ContentValues()
        cv.put("name", name)
        cv.put("type", type.name)
        cv.put("url", url)
        cv.put("username", username)
        if (newPassword != null) cv.put("password", Crypto.encrypt(newPassword))
        cv.put("epg_url", epgUrl)
        cv.put("user_agent", userAgent)
        cv.put("last_refresh", 0L)
        cv.put("status", "")
        cv.put("status_message", "")
        db.update("providers", cv, "id = ?", arrayOf(id.toString()))
    }

    suspend fun deleteProvider(id: Long): Unit = withContext(Dispatchers.IO) {
        db.delete("providers", "id = ?", arrayOf(id.toString()))
    }

    suspend fun updateProviderAuth(id: Long, auth: XtreamAuth, streamFormat: String, allowedFormats: String) {
        withContext(Dispatchers.IO) {
            val cv = ContentValues()
            cv.put("expires_at", auth.expiresAt)
            cv.put("max_connections", auth.maxConnections)
            cv.put("active_connections", auth.activeConnections)
            cv.put("stream_format", streamFormat)
            cv.put("allowed_formats", allowedFormats)
            db.update("providers", cv, "id = ?", arrayOf(id.toString()))
        }
    }

    suspend fun setDiscoveredEpgUrl(id: Long, epgUrl: String) {
        if (epgUrl.isBlank()) return
        withContext(Dispatchers.IO) {
            db.execSQL(
                "UPDATE providers SET epg_url = ? WHERE id = ? AND (epg_url IS NULL OR epg_url = '')",
                arrayOf(epgUrl.trim(), id.toString())
            )
        }
    }

    suspend fun finishRefresh(id: Long, time: Long, message: String) {
        withContext(Dispatchers.IO) {
            val cv = ContentValues()
            cv.put("last_refresh", time)
            cv.put("status", "ok")
            cv.put("status_message", message)
            db.update("providers", cv, "id = ?", arrayOf(id.toString()))
        }
    }

    suspend fun markRefreshFailed(id: Long, message: String) {
        withContext(Dispatchers.IO) {
            val cv = ContentValues()
            cv.put("status", "error")
            cv.put("status_message", message.take(500))
            db.update("providers", cv, "id = ?", arrayOf(id.toString()))
        }
    }

    // ---------------------------------------------------------------- playlist sync

    /** Opens a streaming writer for one playlist sync. Use it on a single IO coroutine. */
    fun openPlaylistWriter(providerId: Long, syncId: Long): PlaylistWriter = PlaylistWriter(db, providerId, syncId)

    /**
     * Replaces the whole playlist of a provider using batched transactions. Existing rows are
     * updated in place (favorites and local IDs survive), new rows inserted and removed rows
     * deleted at the end. For very large playlists callers should use [openPlaylistWriter]
     * directly so they can stream entries and publish progress.
     */
    suspend fun replacePlaylist(providerId: Long, playlist: ParsedPlaylist): Int = withContext(Dispatchers.IO) {
        val syncId = System.currentTimeMillis() * 1000L + (syncSequence.getAndIncrement() % 1000)
        val writer = PlaylistWriter(db, providerId, syncId)
        try {
            writer.addCategories(playlist.categories)
            for (batch in playlist.media.chunked(500)) writer.writeBatch(batch)
            writer.finish()
        } finally {
            writer.close()
        }
        playlist.media.size
    }

    /** Inserts/updates the episodes of a series (lazy loaded from get_series_info). */
    suspend fun upsertEpisodes(providerId: Long, seriesRemoteId: String, episodes: List<ParsedMedia>): Int =
        withContext(Dispatchers.IO) {
            val database = db
            database.beginTransaction()
            val insertStmt = database.compileStatement(INSERT_MEDIA_SQL)
            val updateStmt = database.compileStatement(UPDATE_MEDIA_SQL)
            try {
                database.execSQL(
                    "UPDATE media SET sync_token = 0 WHERE provider_id = ? AND kind = 'EPISODE' AND series_remote_id = ?",
                    arrayOf(providerId, seriesRemoteId)
                )
                val existingIds = HashMap<String, Long>(episodes.size * 2)
                database.rawQuery(
                    "SELECT id, kind, remote_id FROM media WHERE provider_id = ? AND kind = 'EPISODE' AND series_remote_id = ?",
                    arrayOf(providerId.toString(), seriesRemoteId)
                ).use { c ->
                    while (c.moveToNext()) existingIds[c.getString(1) + "\u0000" + c.getString(2)] = c.getLong(0)
                }
                for (ep in episodes) {
                    val key = ep.kind.name + "\u0000" + ep.remoteId
                    val existing = existingIds[key]
                    if (existing != null) {
                        bindUpdateMedia(updateStmt, existing, ep, 0L)
                        updateStmt.executeUpdateDelete()
                    } else {
                        bindInsertMedia(insertStmt, providerId, ep, 0L)
                        existingIds[key] = insertStmt.executeInsert()
                    }
                }
                database.execSQL(
                    "DELETE FROM media WHERE provider_id = ? AND kind = 'EPISODE' AND series_remote_id = ? AND sync_token = 0",
                    arrayOf(providerId, seriesRemoteId)
                )
                database.setTransactionSuccessful()
                episodes.size
            } finally {
                database.endTransaction()
                insertStmt.close()
                updateStmt.close()
            }
        }

    private fun bindInsertMedia(stmt: SQLiteStatement, providerId: Long, m: ParsedMedia, categoryId: Long) {
        stmt.clearBindings()
        stmt.bindLong(1, providerId)
        stmt.bindString(2, m.kind.name)
        stmt.bindString(3, m.remoteId)
        stmt.bindLong(4, categoryId)
        stmt.bindString(5, m.name)
        stmt.bindString(6, m.logo)
        stmt.bindString(7, m.epgId.uppercase(Locale.ROOT))
        stmt.bindString(8, m.streamId)
        stmt.bindString(9, m.streamExt)
        stmt.bindString(10, m.streamUrl)
        stmt.bindString(11, m.userAgent)
        stmt.bindString(12, m.referrer)
        stmt.bindString(13, m.rating)
        stmt.bindString(14, m.year)
        stmt.bindString(15, m.plot)
        stmt.bindString(16, m.genre)
        stmt.bindLong(17, m.durationSec.toLong())
        stmt.bindString(18, m.seriesRemoteId)
        stmt.bindLong(19, m.season.toLong())
        stmt.bindLong(20, m.episode.toLong())
        stmt.bindLong(21, m.addedAt)
        stmt.bindLong(22, m.sortOrder.toLong())
        stmt.bindLong(23, m.channelNumber.toLong())
    }

    private fun bindUpdateMedia(stmt: SQLiteStatement, id: Long, m: ParsedMedia, categoryId: Long) {
        stmt.clearBindings()
        stmt.bindLong(1, categoryId)
        stmt.bindString(2, m.name)
        stmt.bindString(3, m.logo)
        stmt.bindString(4, m.epgId.uppercase(Locale.ROOT))
        stmt.bindString(5, m.streamId)
        stmt.bindString(6, m.streamExt)
        stmt.bindString(7, m.streamUrl)
        stmt.bindString(8, m.userAgent)
        stmt.bindString(9, m.referrer)
        stmt.bindString(10, m.rating)
        stmt.bindString(11, m.year)
        stmt.bindString(12, m.plot)
        stmt.bindString(13, m.genre)
        stmt.bindLong(14, m.durationSec.toLong())
        stmt.bindString(15, m.seriesRemoteId)
        stmt.bindLong(16, m.season.toLong())
        stmt.bindLong(17, m.episode.toLong())
        stmt.bindLong(18, m.addedAt)
        stmt.bindLong(19, m.sortOrder.toLong())
        stmt.bindLong(20, m.channelNumber.toLong())
        stmt.bindLong(21, id)
    }

    suspend fun updateMediaMeta(mediaId: Long, patch: MediaMetaPatch) {
        withContext(Dispatchers.IO) {
            val cv = ContentValues()
            if (patch.plot.isNotBlank()) cv.put("plot", patch.plot)
            if (patch.genre.isNotBlank()) cv.put("genre", patch.genre)
            if (patch.durationSec > 0) cv.put("duration_sec", patch.durationSec)
            if (patch.year.isNotBlank()) cv.put("year", patch.year)
            if (patch.rating.isNotBlank()) cv.put("rating", patch.rating)
            if (patch.logo.isNotBlank()) cv.put("logo", patch.logo)
            if (cv.size() > 0) db.update("media", cv, "id = ?", arrayOf(mediaId.toString()))
        }
    }

    // ---------------------------------------------------------------- EPG

    /**
     * Replaces the whole EPG of a provider atomically from a plain or gzip XMLTV stream.
     * Returns the number of programmes imported. On parse/network error the previous EPG is kept.
     */
    suspend fun importEpg(providerId: Long, input: InputStream): Int = withContext(Dispatchers.IO) {
        val database = db
        database.beginTransaction()
        var count = 0
        val insert = database.compileStatement(
            "INSERT INTO epg(provider_id, epg_id, start, end, title, desc, category) VALUES(?,?,?,?,?,?,?)"
        )
        try {
            database.delete("epg", "provider_id = ?", arrayOf(providerId.toString()))
            val aliases = HashMap<String, String>(1024)
            val presentIds = HashSet<String>(1024)
            val parser = XmltvParser(
                onAlias = { id, norm ->
                    if (norm.isNotEmpty() && aliases.size < 250_000) {
                        aliases.putIfAbsent(norm, id)
                        val stripped = Fmt.stripQualitySuffix(norm)
                        if (stripped.isNotEmpty() && stripped != norm) aliases.putIfAbsent(stripped, id)
                    }
                },
                onProgramme = { epgId, start, end, title, desc, category ->
                    presentIds.add(epgId)
                    insert.clearBindings()
                    insert.bindLong(1, providerId)
                    insert.bindString(2, epgId)
                    insert.bindLong(3, start)
                    insert.bindLong(4, end)
                    insert.bindString(5, title.take(300))
                    insert.bindString(6, desc.take(5000))
                    insert.bindString(7, category.take(200))
                    insert.executeInsert()
                    count++
                },
            )
            parser.parse(input)

            if (aliases.isNotEmpty() && presentIds.isNotEmpty()) {
                resolveEpgAliases(database, providerId, aliases, presentIds)
            }
            database.setTransactionSuccessful()
        } finally {
            database.endTransaction()
            insert.close()
        }
        count
    }

    /** Links channels that have no usable tvg-id to XMLTV channels by normalized display name. */
    private fun resolveEpgAliases(
        database: SQLiteDatabase,
        providerId: Long,
        aliases: Map<String, String>,
        presentIds: Set<String>,
    ) {
        val updates = ArrayList<Pair<Long, String>>()
        database.rawQuery(
            "SELECT id, epg_id, name FROM media WHERE provider_id = ? AND kind = 'LIVE'",
            arrayOf(providerId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val current = c.getString(1).orEmpty()
                if (current.isNotEmpty() && current in presentIds) continue
                val name = c.getString(2).orEmpty()
                val norm = Fmt.normalizeEpgName(name)
                val candidate = aliases[norm] ?: aliases[Fmt.stripQualitySuffix(norm)]
                if (candidate != null && candidate != current && candidate in presentIds) {
                    updates.add(id to candidate)
                }
            }
        }
        if (updates.isEmpty()) return
        val stmt = database.compileStatement("UPDATE media SET epg_id = ? WHERE id = ?")
        try {
            for ((id, epgId) in updates) {
                stmt.clearBindings()
                stmt.bindString(1, epgId)
                stmt.bindLong(2, id)
                stmt.executeUpdateDelete()
            }
        } finally {
            stmt.close()
        }
    }

    suspend fun getEpgCount(providerId: Long): Int = withContext(Dispatchers.IO) {
        db.rawQuery("SELECT COUNT(*) FROM epg WHERE provider_id = ?", arrayOf(providerId.toString())).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    /** Now/next programme for every EPG id that has programmes around [now]. */
    suspend fun getNowNextMap(providerId: Long, now: Long, windowHours: Int = 8): Map<String, EpgNowNext> =
        withContext(Dispatchers.IO) {
            val horizon = now + windowHours * 3600_000L
            val byId = HashMap<String, ArrayList<EpgProgram>>(1024)
            db.rawQuery(
                "SELECT epg_id, start, end, title, desc, category FROM epg WHERE provider_id = ? AND end > ? AND start < ? ORDER BY epg_id, start",
                arrayOf(providerId.toString(), now.toString(), horizon.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    val p = EpgProgram(id, c.getLong(1), c.getLong(2), c.getString(3).orEmpty(), c.getString(4).orEmpty(), c.getString(5).orEmpty())
                    byId.getOrPut(id) { ArrayList(4) }.add(p)
                }
            }
            val result = HashMap<String, EpgNowNext>(byId.size * 2)
            for ((id, list) in byId) {
                var current: EpgProgram? = null
                for (p in list) {
                    if (p.start <= now && p.end > now) current = p
                }
                val threshold = current?.end ?: now
                var next: EpgProgram? = null
                for (p in list) {
                    if (p.start >= threshold && p.start > now) {
                        if (next == null || p.start < next.start) next = p
                    }
                }
                result[id] = EpgNowNext(current, next)
            }
            result
        }

    private fun computeNowNext(list: List<EpgProgram>, now: Long): EpgNowNext {
        var current: EpgProgram? = null
        for (p in list) {
            if (p.start <= now && p.end > now) current = p
        }
        val threshold = current?.end ?: now
        var next: EpgProgram? = null
        for (p in list) {
            if (p.start >= threshold && p.start > now) {
                if (next == null || p.start < next.start) next = p
            }
        }
        return EpgNowNext(current, next)
    }

    /**
     * Bounded now/next lookup for a page of channels. Avoids loading EPG rows for the whole
     * provider (tens of thousands of channels on large panels).
     */
    suspend fun getNowNextForEpgIds(
        providerId: Long,
        epgIds: Collection<String>,
        now: Long,
        windowHours: Int = 8,
    ): Map<String, EpgNowNext> = withContext(Dispatchers.IO) {
        val ids = epgIds.asSequence().map { it.trim().uppercase(Locale.ROOT) }.filter { it.isNotEmpty() }.distinct().toList()
        if (ids.isEmpty()) return@withContext emptyMap()
        val horizon = now + windowHours * 3600_000L
        val byId = HashMap<String, ArrayList<EpgProgram>>(ids.size * 2)
        for (chunk in ids.chunked(300)) {
            val placeholders = chunk.joinToString(",") { "?" }
            val args = ArrayList<String>(chunk.size + 3)
            args.add(providerId.toString())
            args.addAll(chunk)
            args.add(now.toString())
            args.add(horizon.toString())
            db.rawQuery(
                "SELECT epg_id, start, end, title, desc, category FROM epg WHERE provider_id = ? AND epg_id IN ($placeholders) AND end > ? AND start < ? ORDER BY epg_id, start",
                args.toTypedArray()
            ).use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    byId.getOrPut(id) { ArrayList(4) }.add(
                        EpgProgram(id, c.getLong(1), c.getLong(2), c.getString(3).orEmpty(), c.getString(4).orEmpty(), c.getString(5).orEmpty())
                    )
                }
            }
        }
        val result = HashMap<String, EpgNowNext>(byId.size * 2)
        for ((id, list) in byId) result[id] = computeNowNext(list, now)
        result
    }

    suspend fun getNowNext(providerId: Long, epgId: String, now: Long): EpgNowNext = withContext(Dispatchers.IO) {
        val key = epgId.trim().uppercase(Locale.ROOT)
        if (key.isEmpty()) return@withContext EpgNowNext()
        val list = ArrayList<EpgProgram>(6)
        db.rawQuery(
            "SELECT epg_id, start, end, title, desc, category FROM epg WHERE provider_id = ? AND epg_id = ? AND end > ? ORDER BY start LIMIT 8",
            arrayOf(providerId.toString(), key, (now - 6 * 3600_000L).toString())
        ).use { c ->
            while (c.moveToNext()) {
                list.add(EpgProgram(c.getString(0), c.getLong(1), c.getLong(2), c.getString(3).orEmpty(), c.getString(4).orEmpty(), c.getString(5).orEmpty()))
            }
        }
        var current: EpgProgram? = null
        for (p in list) if (p.start <= now && p.end > now) current = p
        val threshold = current?.end ?: now
        val next = list.firstOrNull { it.start >= threshold && it.start > now }
        EpgNowNext(current, next)
    }

    /** All programmes overlapping [windowStart, windowEnd), indexed by upper-case EPG id. */
    suspend fun getProgramsInWindow(providerId: Long, windowStart: Long, windowEnd: Long): Map<String, List<EpgProgram>> =
        withContext(Dispatchers.IO) {
            val map = HashMap<String, ArrayList<EpgProgram>>(512)
            db.rawQuery(
                "SELECT epg_id, start, end, title, desc, category FROM epg WHERE provider_id = ? AND end > ? AND start < ? ORDER BY epg_id, start",
                arrayOf(providerId.toString(), windowStart.toString(), windowEnd.toString())
            ).use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    map.getOrPut(id) { ArrayList(6) }.add(
                        EpgProgram(id, c.getLong(1), c.getLong(2), c.getString(3).orEmpty(), c.getString(4).orEmpty(), c.getString(5).orEmpty())
                    )
                }
            }
            map
        }

    /** Programmes overlapping the window for a bounded set of EPG ids (chunked IN queries). */
    suspend fun getProgramsForEpgIds(
        providerId: Long,
        epgIds: Collection<String>,
        windowStart: Long,
        windowEnd: Long,
    ): Map<String, List<EpgProgram>> = withContext(Dispatchers.IO) {
        val ids = epgIds.asSequence().map { it.trim().uppercase(Locale.ROOT) }.filter { it.isNotEmpty() }.distinct().toList()
        if (ids.isEmpty()) return@withContext emptyMap()
        val map = HashMap<String, ArrayList<EpgProgram>>(ids.size * 2)
        for (chunk in ids.chunked(200)) {
            val placeholders = chunk.joinToString(",") { "?" }
            val args = ArrayList<String>(chunk.size + 3)
            args.add(providerId.toString())
            args.addAll(chunk)
            args.add(windowStart.toString())
            args.add(windowEnd.toString())
            db.rawQuery(
                "SELECT epg_id, start, end, title, desc, category FROM epg WHERE provider_id = ? AND epg_id IN ($placeholders) AND end > ? AND start < ? ORDER BY epg_id, start",
                args.toTypedArray()
            ).use { c ->
                while (c.moveToNext()) {
                    val id = c.getString(0)
                    map.getOrPut(id) { ArrayList(6) }.add(
                        EpgProgram(id, c.getLong(1), c.getLong(2), c.getString(3).orEmpty(), c.getString(4).orEmpty(), c.getString(5).orEmpty())
                    )
                }
            }
        }
        map
    }

    // ---------------------------------------------------------------- categories & media queries

    private fun mediaColumns(alias: String = "m"): String =
        "${alias}.id, ${alias}.provider_id, ${alias}.kind, ${alias}.remote_id, ${alias}.category_id, ${alias}.name, " +
            "${alias}.logo, ${alias}.epg_id, ${alias}.favorite, ${alias}.stream_id, ${alias}.stream_ext, ${alias}.stream_url, " +
            "${alias}.user_agent, ${alias}.referrer, ${alias}.rating, ${alias}.year, ${alias}.plot, ${alias}.genre, " +
            "${alias}.duration_sec, ${alias}.series_remote_id, ${alias}.season, ${alias}.episode, ${alias}.added_at, " +
            "${alias}.sort_order, ${alias}.channel_number"

    private fun Cursor.toMedia(): MediaItem = MediaItem(
        id = getLong(0),
        providerId = getLong(1),
        kind = MediaKind.valueOf(getString(2)),
        remoteId = getString(3).orEmpty(),
        categoryId = getLong(4),
        name = getString(5).orEmpty(),
        logo = getString(6).orEmpty(),
        epgId = getString(7).orEmpty(),
        favorite = getInt(8) != 0,
        streamId = getString(9).orEmpty(),
        streamExt = getString(10).orEmpty(),
        streamUrl = getString(11).orEmpty(),
        userAgent = getString(12).orEmpty(),
        referrer = getString(13).orEmpty(),
        rating = getString(14).orEmpty(),
        year = getString(15).orEmpty(),
        plot = getString(16).orEmpty(),
        genre = getString(17).orEmpty(),
        durationSec = getInt(18),
        seriesRemoteId = getString(19).orEmpty(),
        season = getInt(20),
        episode = getInt(21),
        addedAt = getLong(22),
        sortOrder = getInt(23),
        channelNumber = getInt(24),
    )

    suspend fun getCategoriesWithCounts(providerId: Long, kind: CategoryKind): List<Category> = withContext(Dispatchers.IO) {
        val out = ArrayList<Category>()
        // Category kind VOD maps to media kind MOVIE (LIVE -> LIVE, SERIES -> SERIES).
        val mediaKind = when (kind) {
            CategoryKind.LIVE -> "LIVE"
            CategoryKind.VOD -> "MOVIE"
            CategoryKind.SERIES -> "SERIES"
        }
        val pid = providerId.toString()
        // Aggregate counts once with the (provider_id, kind, category_id) index. Correlated
        // subqueries per category scanned the whole media table hundreds of times on 160k+ rows.
        val counts = HashMap<Long, Int>(64)
        db.rawQuery(
            "SELECT category_id, COUNT(*) FROM media WHERE provider_id = ? AND kind = ? GROUP BY category_id",
            arrayOf(pid, mediaKind)
        ).use { c ->
            while (c.moveToNext()) counts[c.getLong(0)] = c.getInt(1)
        }
        if (counts.isEmpty()) return@withContext out
        db.rawQuery(
            """
            SELECT c.id, c.provider_id, c.kind, c.remote_id, c.name, c.sort_order, c.hidden
            FROM categories c
            WHERE c.provider_id = ? AND c.kind = ? AND c.hidden = 0
            ORDER BY c.sort_order ASC, c.name COLLATE NOCASE ASC
            """.trimIndent(),
            arrayOf(pid, kind.name)
        ).use { c ->
            while (c.moveToNext()) {
                val id = c.getLong(0)
                val count = counts[id] ?: 0
                if (count <= 0) continue
                out.add(
                    Category(
                        id = id, providerId = c.getLong(1), kind = CategoryKind.valueOf(c.getString(2)),
                        remoteId = c.getString(3).orEmpty(), name = c.getString(4).orEmpty(), sortOrder = c.getInt(5),
                        hidden = c.getInt(6) != 0, count = count,
                    )
                )
            }
        }
        out
    }

    suspend fun getLiveCounts(providerId: Long): LiveCounts = withContext(Dispatchers.IO) {
        val p = arrayOf(providerId.toString())
        fun scalar(sql: String): Int = db.rawQuery(sql, p).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
        LiveCounts(
            total = scalar("SELECT COUNT(*) FROM media WHERE provider_id = ? AND kind = 'LIVE'"),
            favorites = scalar("SELECT COUNT(*) FROM media WHERE provider_id = ? AND kind = 'LIVE' AND favorite = 1"),
            recent = scalar("SELECT COUNT(DISTINCT h.media_id) FROM history h JOIN media m ON m.id = h.media_id WHERE h.provider_id = ? AND m.kind = 'LIVE'"),
        )
    }

    /**
     * Live channels for a scope: [SCOPE_ALL] (-1), [SCOPE_FAVORITES] (-2), [SCOPE_RECENT] (-3) or a
     * positive category id. Optional [limit]/[offset] enable progressive page loading for huge
     * providers without loading every channel into memory.
     */
    suspend fun getLiveChannels(
        providerId: Long,
        scope: Long = SCOPE_ALL,
        limit: Int? = null,
        offset: Int = 0,
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val out = ArrayList<MediaItem>(limit ?: 64)
        val p = providerId.toString()
        var sql: String
        var args: List<String>
        when {
            scope == SCOPE_FAVORITES -> {
                sql = "SELECT ${mediaColumns("m")} FROM media m WHERE m.provider_id = ? AND m.kind = 'LIVE' AND m.favorite = 1 ORDER BY m.name COLLATE NOCASE"
                args = listOf(p)
            }
            scope == SCOPE_RECENT -> {
                sql = "SELECT ${mediaColumns("m")} FROM history h JOIN media m ON m.id = h.media_id WHERE h.provider_id = ? AND m.kind = 'LIVE' ORDER BY h.last_watched DESC LIMIT 100"
                args = listOf(p)
            }
            scope > 0 -> {
                sql = "SELECT ${mediaColumns("m")} FROM media m WHERE m.provider_id = ? AND m.kind = 'LIVE' AND m.category_id = ? ORDER BY m.sort_order ASC, m.id ASC"
                args = listOf(p, scope.toString())
            }
            else -> {
                sql = "SELECT ${mediaColumns("m")} FROM media m WHERE m.provider_id = ? AND m.kind = 'LIVE' ORDER BY m.category_id ASC, m.sort_order ASC, m.id ASC"
                args = listOf(p)
            }
        }
        if (limit != null && scope != SCOPE_RECENT) {
            sql += " LIMIT ? OFFSET ?"
            args = args + listOf(limit.coerceAtLeast(1).toString(), offset.coerceAtLeast(0).toString())
        }
        db.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) out.add(c.toMedia())
        }
        out
    }

    suspend fun getCatalogItems(
        providerId: Long,
        kind: MediaKind,
        categoryId: Long?,
        limit: Int? = null,
        offset: Int = 0,
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val out = ArrayList<MediaItem>(limit ?: 64)
        var sql: String
        var args: List<String>
        if (categoryId != null && categoryId > 0) {
            sql = "SELECT ${mediaColumns("m")} FROM media m WHERE m.provider_id = ? AND m.kind = ? AND m.category_id = ? ORDER BY m.sort_order ASC, m.name COLLATE NOCASE"
            args = listOf(providerId.toString(), kind.name, categoryId.toString())
        } else {
            sql = "SELECT ${mediaColumns("m")} FROM media m WHERE m.provider_id = ? AND m.kind = ? ORDER BY m.sort_order ASC, m.name COLLATE NOCASE"
            args = listOf(providerId.toString(), kind.name)
        }
        if (limit != null) {
            sql += " LIMIT ? OFFSET ?"
            args = args + listOf(limit.coerceAtLeast(1).toString(), offset.coerceAtLeast(0).toString())
        }
        db.rawQuery(sql, args.toTypedArray()).use { c ->
            while (c.moveToNext()) out.add(c.toMedia())
        }
        out
    }

    suspend fun getSeriesEpisodes(providerId: Long, seriesRemoteId: String): List<MediaItem> = withContext(Dispatchers.IO) {
        val out = ArrayList<MediaItem>()
        db.rawQuery(
            "SELECT ${mediaColumns("m")} FROM media m WHERE m.provider_id = ? AND m.kind = 'EPISODE' AND m.series_remote_id = ? ORDER BY m.season ASC, m.episode ASC, m.sort_order ASC",
            arrayOf(providerId.toString(), seriesRemoteId)
        ).use { c ->
            while (c.moveToNext()) out.add(c.toMedia())
        }
        out
    }

    suspend fun getMediaById(id: Long): MediaItem? = withContext(Dispatchers.IO) {
        db.rawQuery("SELECT ${mediaColumns("m")} FROM media m WHERE m.id = ?", arrayOf(id.toString())).use { c ->
            if (c.moveToFirst()) c.toMedia() else null
        }
    }

    suspend fun toggleFavorite(mediaId: Long): Boolean = withContext(Dispatchers.IO) {
        db.execSQL("UPDATE media SET favorite = CASE favorite WHEN 0 THEN 1 ELSE 0 END WHERE id = ?", arrayOf(mediaId.toString()))
        db.rawQuery("SELECT favorite FROM media WHERE id = ?", arrayOf(mediaId.toString())).use { c ->
            if (c.moveToFirst()) c.getInt(0) != 0 else false
        }
    }

    suspend fun search(
        providerId: Long,
        query: String,
        kinds: List<MediaKind> = listOf(MediaKind.LIVE, MediaKind.MOVIE, MediaKind.SERIES),
        limitPerKind: Int = 40,
    ): List<MediaItem> = withContext(Dispatchers.IO) {
        val q = query.trim()
        if (q.isEmpty()) return@withContext emptyList()
        val escaped = Fmt.escapeLike(q)
        val contains = "%$escaped%"
        val prefix = "$escaped%"
        val out = ArrayList<MediaItem>()
        for (kind in kinds) {
            val sql = """
                SELECT ${mediaColumns("m")} FROM media m
                WHERE m.provider_id = ? AND m.kind = ? AND m.name LIKE ? ESCAPE '\'
                ORDER BY m.favorite DESC,
                         CASE WHEN m.name LIKE ? ESCAPE '\' THEN 0 ELSE 1 END,
                         m.name COLLATE NOCASE ASC
                LIMIT ?
            """.trimIndent()
            db.rawQuery(sql, arrayOf(providerId.toString(), kind.name, contains, prefix, limitPerKind.toString())).use { c ->
                while (c.moveToNext()) out.add(c.toMedia())
            }
        }
        out
    }

    // ---------------------------------------------------------------- history

    suspend fun recordLiveWatch(mediaId: Long, providerId: Long, now: Long = System.currentTimeMillis()) {
        withContext(Dispatchers.IO) {
            db.execSQL(
                "INSERT OR REPLACE INTO history(media_id, provider_id, last_watched, position_ms, duration_ms) VALUES(?,?,?,0,0)",
                arrayOf(mediaId.toString(), providerId.toString(), now.toString())
            )
        }
    }

    suspend fun saveVodProgress(mediaId: Long, providerId: Long, positionMs: Long, durationMs: Long, now: Long = System.currentTimeMillis()) {
        withContext(Dispatchers.IO) {
            db.execSQL(
                "INSERT OR REPLACE INTO history(media_id, provider_id, last_watched, position_ms, duration_ms) VALUES(?,?,?,?,?)",
                arrayOf(mediaId.toString(), providerId.toString(), now.toString(), positionMs.coerceAtLeast(0).toString(), durationMs.coerceAtLeast(0).toString())
            )
        }
    }

    suspend fun getHistory(mediaId: Long): HistoryEntry? = withContext(Dispatchers.IO) {
        db.rawQuery("SELECT media_id, position_ms, duration_ms, last_watched FROM history WHERE media_id = ?", arrayOf(mediaId.toString())).use { c ->
            if (c.moveToFirst()) HistoryEntry(c.getLong(0), c.getLong(1), c.getLong(2), c.getLong(3)) else null
        }
    }

    companion object {
        const val SCOPE_ALL = -1L
        const val SCOPE_FAVORITES = -2L
        const val SCOPE_RECENT = -3L

        private const val INSERT_MEDIA_SQL =
            "INSERT INTO media(provider_id, kind, remote_id, category_id, name, logo, epg_id, favorite, stream_id, stream_ext, stream_url, user_agent, referrer, rating, year, plot, genre, duration_sec, series_remote_id, season, episode, added_at, sort_order, channel_number, sync_token) " +
                "VALUES(?,?,?,?,?,?,?,0,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,1)"

        private const val UPDATE_MEDIA_SQL =
            "UPDATE media SET category_id = ?, name = ?, logo = ?, epg_id = ?, stream_id = ?, stream_ext = ?, stream_url = ?, user_agent = ?, referrer = ?, rating = ?, year = ?, plot = ?, genre = ?, duration_sec = ?, series_remote_id = ?, season = ?, episode = ?, added_at = ?, sort_order = ?, channel_number = ?, sync_token = 1 WHERE id = ?"
    }
}
