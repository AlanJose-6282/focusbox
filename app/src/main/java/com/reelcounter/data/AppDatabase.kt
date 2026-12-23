package com.reelcounter.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate

class ReelEvent(val id: Long, val watchedAt: Long, val creator: String, val caption: String)

class AppDatabase private constructor(context: Context) :
    SQLiteOpenHelper(context.applicationContext, "reelcounter.db", null, 1) {

    companion object {
        private const val DUPLICATE_WINDOW_MS = 15_000L

        @Volatile
        private var instance: AppDatabase? = null

        fun getInstance(context: Context): AppDatabase {
            return instance ?: synchronized(this) {
                instance ?: AppDatabase(context).also { instance = it }
            }
        }
    }

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE reel_events (id INTEGER PRIMARY KEY AUTOINCREMENT, watched_at INTEGER NOT NULL, day TEXT NOT NULL, creator TEXT NOT NULL, caption TEXT NOT NULL, fingerprint TEXT NOT NULL)")
        db.execSQL("CREATE INDEX idx_reel_day ON reel_events(day)")
        db.execSQL("CREATE INDEX idx_reel_fp_time ON reel_events(fingerprint, watched_at)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}

    @Synchronized
    fun record(creator: String, caption: String, fingerprint: String, dedupWindowMs: Long = DUPLICATE_WINDOW_MS): Boolean {
        val now = System.currentTimeMillis()
        val day = LocalDate.now().toString()
        val db = writableDatabase
        if (dedupWindowMs > 0 && fingerprint.isNotBlank()) {
            val cutoff = (now - dedupWindowMs).toString()
            db.rawQuery(
                "SELECT 1 FROM reel_events WHERE fingerprint=? AND watched_at>? LIMIT 1",
                arrayOf(fingerprint, cutoff)
            ).use { cursor ->
                if (cursor.moveToFirst()) return false
            }
        }
        db.execSQL(
            "INSERT INTO reel_events(watched_at,day,creator,caption,fingerprint) VALUES(?,?,?,?,?)",
            arrayOf<Any>(now, day, creator.take(120), caption.take(500), fingerprint.take(200))
        )
        return true
    }

    fun countToday(): Int {
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM reel_events WHERE day=?",
            arrayOf(LocalDate.now().toString())
        ).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun countSince(days: Int): Int {
        readableDatabase.rawQuery(
            "SELECT COUNT(*) FROM reel_events WHERE day>=?",
            arrayOf(LocalDate.now().minusDays((days - 1).toLong()).toString())
        ).use { c ->
            return if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    fun dailyCounts(days: Int): List<Pair<String, Int>> {
        val from = LocalDate.now().minusDays((days - 1).toLong()).toString()
        val out = mutableListOf<Pair<String, Int>>()
        readableDatabase.rawQuery(
            "SELECT day,COUNT(*) FROM reel_events WHERE day>=? GROUP BY day ORDER BY day DESC",
            arrayOf(from)
        ).use { c ->
            while (c.moveToNext()) out.add(c.getString(0) to c.getInt(1))
        }
        return out
    }

    fun history(limit: Int = 100): List<ReelEvent> {
        val out = mutableListOf<ReelEvent>()
        readableDatabase.rawQuery(
            "SELECT id,watched_at,creator,caption FROM reel_events ORDER BY watched_at DESC LIMIT ?",
            arrayOf(limit.toString())
        ).use { c ->
            while (c.moveToNext()) out.add(ReelEvent(c.getLong(0), c.getLong(1), c.getString(2), c.getString(3)))
        }
        return out
    }
}
