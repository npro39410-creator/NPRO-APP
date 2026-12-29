package com.npro.youtubedownloader.database

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import com.npro.youtubedownloader.model.HistoryItem

class HistoryDb(context: Context) :
    SQLiteOpenHelper(context, "npro_yt_history.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """CREATE TABLE history(
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                url TEXT, video_id TEXT, title TEXT, quality TEXT, format TEXT,
                status TEXT, file_name TEXT, file_uri TEXT, size INTEGER,
                created_at INTEGER)"""
        )
    }

    override fun onUpgrade(db: SQLiteDatabase, old: Int, new: Int) {
        db.execSQL("DROP TABLE IF EXISTS history")
        onCreate(db)
    }

    fun insert(
        url: String, videoId: String, title: String,
        quality: String, format: String, status: String
    ): Long {
        val values = ContentValues().apply {
            put("url", url); put("video_id", videoId); put("title", title)
            put("quality", quality); put("format", format); put("status", status)
            put("file_name", ""); put("file_uri", ""); put("size", 0)
            put("created_at", System.currentTimeMillis())
        }
        return writableDatabase.insert("history", null, values)
    }

    fun update(
        rowId: Long, status: String,
        fileName: String = "", fileUri: String = "", size: Long = 0
    ) {
        val values = ContentValues().apply {
            put("status", status); put("file_name", fileName)
            put("file_uri", fileUri); put("size", size)
        }
        writableDatabase.update("history", values, "id=?", arrayOf(rowId.toString()))
    }

    fun list(limit: Int = 100): List<HistoryItem> {
        val out = ArrayList<HistoryItem>()
        readableDatabase.query(
            "history", null, null, null, null, null, "id DESC", limit.toString()
        ).use { c ->
            while (c.moveToNext()) {
                out.add(
                    HistoryItem(
                        rowId = c.getLong(c.getColumnIndexOrThrow("id")),
                        url = c.getString(c.getColumnIndexOrThrow("url")) ?: "",
                        videoId = c.getString(c.getColumnIndexOrThrow("video_id")) ?: "",
                        title = c.getString(c.getColumnIndexOrThrow("title")) ?: "",
                        quality = c.getString(c.getColumnIndexOrThrow("quality")) ?: "",
                        format = c.getString(c.getColumnIndexOrThrow("format")) ?: "",
                        status = c.getString(c.getColumnIndexOrThrow("status")) ?: "",
                        fileName = c.getString(c.getColumnIndexOrThrow("file_name")) ?: "",
                        fileUri = c.getString(c.getColumnIndexOrThrow("file_uri")) ?: "",
                        sizeBytes = c.getLong(c.getColumnIndexOrThrow("size")),
                        createdAt = c.getLong(c.getColumnIndexOrThrow("created_at"))
                    )
                )
            }
        }
        return out
    }

    fun downloads(): List<HistoryItem> =
        list(200).filter { it.status == "done" && it.fileUri.isNotEmpty() }

    fun delete(rowId: Long) {
        writableDatabase.delete("history", "id=?", arrayOf(rowId.toString()))
    }

    fun clearAll() {
        writableDatabase.delete("history", null, null)
    }
}
