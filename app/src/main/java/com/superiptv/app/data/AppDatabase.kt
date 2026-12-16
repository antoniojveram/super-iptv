package com.superiptv.app.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class AppDatabase(context: Context, name: String = "superiptv.db") :
    SQLiteOpenHelper(context.applicationContext, name, null, DB_VERSION) {

    init {
        setWriteAheadLoggingEnabled(true)
    }

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE providers (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                name TEXT NOT NULL,
                type TEXT NOT NULL,
                url TEXT NOT NULL,
                username TEXT NOT NULL DEFAULT '',
                password TEXT NOT NULL DEFAULT '',
                epg_url TEXT NOT NULL DEFAULT '',
                user_agent TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL,
                last_refresh INTEGER NOT NULL DEFAULT 0,
                status TEXT NOT NULL DEFAULT '',
                status_message TEXT NOT NULL DEFAULT '',
                expires_at INTEGER NOT NULL DEFAULT 0,
                max_connections INTEGER NOT NULL DEFAULT 0,
                active_connections INTEGER NOT NULL DEFAULT 0,
                stream_format TEXT NOT NULL DEFAULT 'm3u8',
                allowed_formats TEXT NOT NULL DEFAULT 'm3u8,ts'
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE categories (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                provider_id INTEGER NOT NULL REFERENCES providers(id) ON DELETE CASCADE,
                kind TEXT NOT NULL,
                remote_id TEXT NOT NULL,
                name TEXT NOT NULL,
                sort_order INTEGER NOT NULL DEFAULT 0,
                hidden INTEGER NOT NULL DEFAULT 0,
                sync_token INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE UNIQUE INDEX idx_categories_key ON categories(provider_id, kind, remote_id)")
        db.execSQL("CREATE INDEX idx_categories_kind ON categories(provider_id, kind, sort_order)")

        db.execSQL(
            """
            CREATE TABLE media (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                provider_id INTEGER NOT NULL REFERENCES providers(id) ON DELETE CASCADE,
                kind TEXT NOT NULL,
                remote_id TEXT NOT NULL,
                category_id INTEGER NOT NULL DEFAULT 0,
                name TEXT NOT NULL,
                logo TEXT NOT NULL DEFAULT '',
                epg_id TEXT NOT NULL DEFAULT '',
                favorite INTEGER NOT NULL DEFAULT 0,
                stream_id TEXT NOT NULL DEFAULT '',
                stream_ext TEXT NOT NULL DEFAULT '',
                stream_url TEXT NOT NULL DEFAULT '',
                user_agent TEXT NOT NULL DEFAULT '',
                referrer TEXT NOT NULL DEFAULT '',
                rating TEXT NOT NULL DEFAULT '',
                year TEXT NOT NULL DEFAULT '',
                plot TEXT NOT NULL DEFAULT '',
                genre TEXT NOT NULL DEFAULT '',
                duration_sec INTEGER NOT NULL DEFAULT 0,
                series_remote_id TEXT NOT NULL DEFAULT '',
                season INTEGER NOT NULL DEFAULT 0,
                episode INTEGER NOT NULL DEFAULT 0,
                added_at INTEGER NOT NULL DEFAULT 0,
                sort_order INTEGER NOT NULL DEFAULT 0,
                channel_number INTEGER NOT NULL DEFAULT 0,
                sync_token INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE UNIQUE INDEX idx_media_key ON media(provider_id, kind, remote_id)")
        db.execSQL("CREATE INDEX idx_media_cat ON media(provider_id, kind, category_id, sort_order)")
        db.execSQL("CREATE INDEX idx_media_series ON media(provider_id, series_remote_id, season, episode)")
        db.execSQL("CREATE INDEX idx_media_epg ON media(provider_id, epg_id)")
        db.execSQL("CREATE INDEX idx_media_fav ON media(provider_id, kind, favorite)")

        db.execSQL(
            """
            CREATE TABLE epg (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                provider_id INTEGER NOT NULL REFERENCES providers(id) ON DELETE CASCADE,
                epg_id TEXT NOT NULL,
                start INTEGER NOT NULL,
                end INTEGER NOT NULL,
                title TEXT NOT NULL,
                desc TEXT NOT NULL DEFAULT '',
                category TEXT NOT NULL DEFAULT ''
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_epg_lookup ON epg(provider_id, epg_id, start, end)")
        db.execSQL("CREATE INDEX idx_epg_window ON epg(provider_id, end, start)")

        db.execSQL(
            """
            CREATE TABLE history (
                media_id INTEGER PRIMARY KEY REFERENCES media(id) ON DELETE CASCADE,
                provider_id INTEGER NOT NULL REFERENCES providers(id) ON DELETE CASCADE,
                last_watched INTEGER NOT NULL,
                position_ms INTEGER NOT NULL DEFAULT 0,
                duration_ms INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_history_provider ON history(provider_id, last_watched)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        // Version 1 is the initial schema. Future migrations go here, step by step.
    }

    companion object {
        const val DB_VERSION = 1
    }
}
