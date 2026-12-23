package com.reelcounter.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import java.time.LocalDate

class ReelEvent(val id: Long, val watchedAt: Long, val creator: String, val caption: String)
class AppDatabase(context: Context) : SQLiteOpenHelper(context, "reelcounter.db", null, 1) {
    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL("CREATE TABLE reel_events (id INTEGER PRIMARY KEY AUTOINCREMENT, watched_at INTEGER NOT NULL, day TEXT NOT NULL, creator TEXT NOT NULL, caption TEXT NOT NULL, fingerprint TEXT NOT NULL)")
        db.execSQL("CREATE INDEX idx_reel_day ON reel_events(day)")
    }
    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {}
    @Synchronized fun record(creator: String, caption: String, fingerprint: String): Boolean {
        val day = LocalDate.now().toString(); val db = writableDatabase
        val prior = db.rawQuery("SELECT watched_at FROM reel_events WHERE fingerprint=? AND watched_at>? ORDER BY watched_at DESC LIMIT 1", arrayOf(fingerprint, (System.currentTimeMillis()-4000).toString()))
        val duplicate = prior.moveToFirst(); prior.close(); if (duplicate) return false
        db.execSQL("INSERT INTO reel_events(watched_at,day,creator,caption,fingerprint) VALUES(?,?,?,?,?)", arrayOf(System.currentTimeMillis(), day, creator.take(120), caption.take(500), fingerprint))
        return true
    }
    fun countToday(): Int { val c=readableDatabase.rawQuery("SELECT COUNT(*) FROM reel_events WHERE day=?", arrayOf(LocalDate.now().toString())); c.moveToFirst(); val n=c.getInt(0); c.close(); return n }
    fun countSince(days: Int): Int { val c=readableDatabase.rawQuery("SELECT COUNT(*) FROM reel_events WHERE day>=?", arrayOf(LocalDate.now().minusDays((days-1).toLong()).toString())); c.moveToFirst(); val n=c.getInt(0); c.close(); return n }
    fun dailyCounts(days: Int): List<Pair<String,Int>> { val from=LocalDate.now().minusDays((days-1).toLong()).toString(); val c=readableDatabase.rawQuery("SELECT day,COUNT(*) FROM reel_events WHERE day>=? GROUP BY day ORDER BY day DESC", arrayOf(from)); val out=mutableListOf<Pair<String,Int>>(); while(c.moveToNext()) out.add(c.getString(0) to c.getInt(1)); c.close(); return out }
    fun history(limit: Int=100): List<ReelEvent> { val c=readableDatabase.rawQuery("SELECT id,watched_at,creator,caption FROM reel_events ORDER BY watched_at DESC LIMIT ?", arrayOf(limit.toString())); val out=mutableListOf<ReelEvent>(); while(c.moveToNext()) out.add(ReelEvent(c.getLong(0),c.getLong(1),c.getString(2),c.getString(3))); c.close(); return out }
}
