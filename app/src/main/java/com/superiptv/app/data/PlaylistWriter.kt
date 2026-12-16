package com.superiptv.app.data

import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteStatement
import com.superiptv.app.core.CategoryKind
import com.superiptv.app.core.MediaKind
import com.superiptv.app.core.ParsedCategory
import com.superiptv.app.core.ParsedMedia
import java.io.Closeable
import java.util.Locale

/**
 * Incremental, low-memory writer for playlist synchronisations.
 *
 * Rows written during a sync are tagged with [syncId]. Existing rows are updated in place by
 * `(provider_id, kind, remote_id)`, which preserves local IDs, favorites and history. Rows that no
 * longer exist are only removed by [finish], so an interrupted import never destroys the previous
 * playlist and progressive UI reads can show newly imported entries while the sync continues.
 *
 * Not thread-safe: use it sequentially from one import coroutine.
 */
class PlaylistWriter(
    private val db: SQLiteDatabase,
    val providerId: Long,
    val syncId: Long,
) : Closeable {

    private val categoryIds = HashMap<String, Long>(64)
    private val touchedCategories = HashSet<Long>(64)
    private var nextCategorySort = 0

    private val updateCategory = db.compileStatement(
        "UPDATE categories SET name = ?, sort_order = ?, sync_token = ? WHERE id = ?"
    )
    private val insertCategory = db.compileStatement(
        "INSERT INTO categories(provider_id, kind, remote_id, name, sort_order, hidden, sync_token) VALUES(?,?,?,?,?,0,?)"
    )
    private val updateMedia = db.compileStatement(
        "UPDATE media SET category_id = ?, name = ?, logo = ?, epg_id = ?, stream_id = ?, stream_ext = ?, stream_url = ?, " +
            "user_agent = ?, referrer = ?, rating = ?, year = ?, plot = ?, genre = ?, duration_sec = ?, series_remote_id = ?, " +
            "season = ?, episode = ?, added_at = ?, sort_order = ?, channel_number = ?, sync_token = ? " +
            "WHERE provider_id = ? AND kind = ? AND remote_id = ?"
    )
    private val insertMedia = db.compileStatement(
        "INSERT INTO media(provider_id, kind, remote_id, category_id, name, logo, epg_id, favorite, stream_id, stream_ext, " +
            "stream_url, user_agent, referrer, rating, year, plot, genre, duration_sec, series_remote_id, season, episode, " +
            "added_at, sort_order, channel_number, sync_token) VALUES(?,?,?,?,?,?,?,0,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?,?)"
    )

    init {
        db.rawQuery(
            "SELECT id, kind, remote_id FROM categories WHERE provider_id = ?",
            arrayOf(providerId.toString())
        ).use { c ->
            while (c.moveToNext()) {
                categoryIds[c.getString(1) + "\u0000" + c.getString(2)] = c.getLong(0)
            }
        }
    }

    private fun categoryKey(kind: CategoryKind, remoteId: String) = kind.name + "\u0000" + remoteId

    private fun insertCategoryRow(kind: CategoryKind, remoteId: String, name: String, sortOrder: Int): Long {
        insertCategory.clearBindings()
        insertCategory.bindLong(1, providerId)
        insertCategory.bindString(2, kind.name)
        insertCategory.bindString(3, remoteId)
        insertCategory.bindString(4, name)
        insertCategory.bindLong(5, sortOrder.toLong())
        insertCategory.bindLong(6, syncId)
        val id = insertCategory.executeInsert()
        categoryIds[categoryKey(kind, remoteId)] = id
        touchedCategories.add(id)
        if (sortOrder >= nextCategorySort) nextCategorySort = sortOrder + 1
        return id
    }

    private fun updateCategoryRow(id: Long, name: String, sortOrder: Int) {
        if (!touchedCategories.add(id)) return
        updateCategory.clearBindings()
        updateCategory.bindString(1, name)
        updateCategory.bindLong(2, sortOrder.toLong())
        updateCategory.bindLong(3, syncId)
        updateCategory.bindLong(4, id)
        updateCategory.executeUpdateDelete()
        if (sortOrder >= nextCategorySort) nextCategorySort = sortOrder + 1
    }

    /** Upserts provider categories (Xtream returns their real names and ordering). */
    fun addCategories(categories: List<ParsedCategory>) {
        if (categories.isEmpty()) return
        db.beginTransaction()
        try {
            for (c in categories) {
                val remote = c.remoteId.ifEmpty { "__other__" }
                val name = c.name.ifBlank { "Sin categoría" }
                val existing = categoryIds[categoryKey(c.kind, remote)]
                if (existing != null) {
                    updateCategoryRow(existing, name, c.sortOrder)
                } else {
                    insertCategoryRow(c.kind, remote, name, c.sortOrder)
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Resolves (and lazily creates/updates) the category of an M3U entry. Must run inside a transaction. */
    private fun resolveCategoryLocked(m: ParsedMedia): Long {
        val remote = m.categoryRemoteId.ifEmpty { "__other__" }
        val key = categoryKey(m.categoryKind, remote)
        val existing = categoryIds[key]
        val fallbackName = when {
            m.categoryRemoteId.isNotEmpty() && !m.categoryRemoteId.all { it.isDigit() } -> m.categoryRemoteId
            m.categoryKind == CategoryKind.LIVE -> "Otros canales"
            m.categoryKind == CategoryKind.VOD -> "Otras películas"
            else -> "Otras series"
        }
        return if (existing != null) {
            if (existing !in touchedCategories) {
                // Existing category from a previous sync that was not present in addCategories
                // (typical for M3U groups): refresh its sync tag, name and order.
                updateCategoryRow(existing, fallbackName, nextCategorySort)
            }
            existing
        } else {
            insertCategoryRow(m.categoryKind, remote, fallbackName, nextCategorySort)
        }
    }

    /**
     * Writes one batch in its own transaction. Existing rows keep their IDs/favorites and are
     * updated in place. Returns the number of entries processed.
     */
    fun writeBatch(items: List<ParsedMedia>): Int {
        if (items.isEmpty()) return 0
        db.beginTransaction()
        try {
            for (m in items) {
                val categoryId = if (m.kind == MediaKind.EPISODE) 0L else resolveCategoryLocked(m)
                bindUpdateMedia(m, categoryId)
                val updated = updateMedia.executeUpdateDelete()
                if (updated == 0) {
                    bindInsertMedia(m, categoryId)
                    insertMedia.executeInsert()
                }
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return items.size
    }

    /** Removes entries that were not seen in this sync. Call only after a fully successful import. */
    fun finish() {
        db.beginTransaction()
        try {
            db.execSQL("DELETE FROM media WHERE provider_id = ? AND sync_token <> ?", arrayOf(providerId, syncId))
            db.execSQL("DELETE FROM categories WHERE provider_id = ? AND sync_token <> ?", arrayOf(providerId, syncId))
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    private fun bindUpdateMedia(m: ParsedMedia, categoryId: Long) {
        updateMedia.clearBindings()
        updateMedia.bindLong(1, categoryId)
        updateMedia.bindString(2, m.name)
        updateMedia.bindString(3, m.logo)
        updateMedia.bindString(4, m.epgId.uppercase(Locale.ROOT))
        updateMedia.bindString(5, m.streamId)
        updateMedia.bindString(6, m.streamExt)
        updateMedia.bindString(7, m.streamUrl)
        updateMedia.bindString(8, m.userAgent)
        updateMedia.bindString(9, m.referrer)
        updateMedia.bindString(10, m.rating)
        updateMedia.bindString(11, m.year)
        updateMedia.bindString(12, m.plot)
        updateMedia.bindString(13, m.genre)
        updateMedia.bindLong(14, m.durationSec.toLong())
        updateMedia.bindString(15, m.seriesRemoteId)
        updateMedia.bindLong(16, m.season.toLong())
        updateMedia.bindLong(17, m.episode.toLong())
        updateMedia.bindLong(18, m.addedAt)
        updateMedia.bindLong(19, m.sortOrder.toLong())
        updateMedia.bindLong(20, m.channelNumber.toLong())
        updateMedia.bindLong(21, syncId)
        updateMedia.bindLong(22, providerId)
        updateMedia.bindString(23, m.kind.name)
        updateMedia.bindString(24, m.remoteId)
    }

    private fun bindInsertMedia(m: ParsedMedia, categoryId: Long) {
        insertMedia.clearBindings()
        insertMedia.bindLong(1, providerId)
        insertMedia.bindString(2, m.kind.name)
        insertMedia.bindString(3, m.remoteId)
        insertMedia.bindLong(4, categoryId)
        insertMedia.bindString(5, m.name)
        insertMedia.bindString(6, m.logo)
        insertMedia.bindString(7, m.epgId.uppercase(Locale.ROOT))
        insertMedia.bindString(8, m.streamId)
        insertMedia.bindString(9, m.streamExt)
        insertMedia.bindString(10, m.streamUrl)
        insertMedia.bindString(11, m.userAgent)
        insertMedia.bindString(12, m.referrer)
        insertMedia.bindString(13, m.rating)
        insertMedia.bindString(14, m.year)
        insertMedia.bindString(15, m.plot)
        insertMedia.bindString(16, m.genre)
        insertMedia.bindLong(17, m.durationSec.toLong())
        insertMedia.bindString(18, m.seriesRemoteId)
        insertMedia.bindLong(19, m.season.toLong())
        insertMedia.bindLong(20, m.episode.toLong())
        insertMedia.bindLong(21, m.addedAt)
        insertMedia.bindLong(22, m.sortOrder.toLong())
        insertMedia.bindLong(23, m.channelNumber.toLong())
        insertMedia.bindLong(24, syncId)
    }

    override fun close() {
        runCatching { updateCategory.close() }
        runCatching { insertCategory.close() }
        runCatching { updateMedia.close() }
        runCatching { insertMedia.close() }
    }
}
