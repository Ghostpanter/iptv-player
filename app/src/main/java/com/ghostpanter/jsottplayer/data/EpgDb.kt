package com.ghostpanter.jsottplayer.data

import android.content.ContentValues
import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class EpgDb(context: Context) : SQLiteOpenHelper(context.applicationContext, "epg.db", null, 1) {

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE programmes (
              playlist_id TEXT NOT NULL,
              channel_id TEXT NOT NULL,
              start_ms INTEGER NOT NULL,
              stop_ms INTEGER NOT NULL,
              title TEXT,
              description TEXT
            )
            """.trimIndent()
        )
        db.execSQL("CREATE INDEX idx_prog_lookup ON programmes(playlist_id, channel_id, start_ms, stop_ms)")
        db.execSQL("CREATE INDEX idx_prog_window ON programmes(playlist_id, start_ms, stop_ms)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        db.execSQL("DROP TABLE IF EXISTS programmes")
        onCreate(db)
    }

    fun replaceAll(playlistId: String, items: Sequence<Programme>): Int {
        val db = writableDatabase
        db.beginTransaction()
        var count = 0
        try {
            db.delete("programmes", "playlist_id=?", arrayOf(playlistId))
            val cv = ContentValues()
            items.forEach { p ->
                cv.clear()
                cv.put("playlist_id", playlistId)
                cv.put("channel_id", p.channelId)
                cv.put("start_ms", p.startMs)
                cv.put("stop_ms", p.stopMs)
                cv.put("title", p.title)
                cv.put("description", p.description)
                db.insert("programmes", null, cv)
                count++
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
        return count
    }

    fun nowNext(playlistId: String, channelId: String, now: Long): NowNext {
        if (channelId.isBlank()) return NowNext(null, null)
        val nowItem = queryOne(
            "playlist_id=? AND channel_id=? AND start_ms<=? AND stop_ms>?",
            arrayOf(playlistId, channelId, now.toString(), now.toString()),
            "start_ms DESC"
        )
        val nextItem = queryOne(
            "playlist_id=? AND channel_id=? AND start_ms>?",
            arrayOf(playlistId, channelId, now.toString()),
            "start_ms ASC"
        )
        return NowNext(nowItem, nextItem)
    }

    fun nowNextBatch(playlistId: String, channelIds: Collection<String>, now: Long): Map<String, NowNext> {
        val out = HashMap<String, NowNext>()
        if (channelIds.isEmpty()) return out
        // Query a loose window around now, then pick now/next in memory. Much faster than N*2 queries.
        val startBound = now - 6L * 60L * 60L * 1000L
        val stopBound = now + 12L * 60L * 60L * 1000L
        val db = readableDatabase
        val cursor = db.query(
            "programmes",
            arrayOf("channel_id", "start_ms", "stop_ms", "title", "description"),
            "playlist_id=? AND stop_ms>? AND start_ms<?",
            arrayOf(playlistId, startBound.toString(), stopBound.toString()),
            null, null, "channel_id, start_ms"
        )
        val wanted = channelIds.toHashSet()
        val nowMap = HashMap<String, Programme>()
        val nextMap = HashMap<String, Programme>()
        cursor.use {
            while (it.moveToNext()) {
                val id = it.getString(0) ?: continue
                if (!wanted.contains(id)) continue
                val p = Programme(id, it.getLong(1), it.getLong(2), it.getString(3) ?: "", it.getString(4) ?: "")
                if (p.startMs <= now && p.stopMs > now) {
                    nowMap[id] = p
                } else if (p.startMs > now) {
                    if (nextMap[id] == null) nextMap[id] = p
                }
            }
        }
        wanted.forEach { id -> out[id] = NowNext(nowMap[id], nextMap[id]) }
        return out
    }

    fun window(
        playlistId: String,
        channelIds: List<String>,
        fromMs: Long,
        toMs: Long
    ): Map<String, List<Programme>> {
        val out = HashMap<String, MutableList<Programme>>()
        if (channelIds.isEmpty()) return out
        channelIds.forEach { out[it] = mutableListOf() }
        val wanted = channelIds.toHashSet()
        val db = readableDatabase
        val cursor = db.query(
            "programmes",
            arrayOf("channel_id", "start_ms", "stop_ms", "title", "description"),
            "playlist_id=? AND stop_ms>? AND start_ms<?",
            arrayOf(playlistId, fromMs.toString(), toMs.toString()),
            null, null, "channel_id, start_ms"
        )
        cursor.use {
            while (it.moveToNext()) {
                val id = it.getString(0) ?: continue
                if (!wanted.contains(id)) continue
                out.getOrPut(id) { mutableListOf() }.add(
                    Programme(id, it.getLong(1), it.getLong(2), it.getString(3) ?: "", it.getString(4) ?: "")
                )
            }
        }
        return out
    }

    fun upcoming(
        playlistId: String,
        channelIds: Collection<String>,
        now: Long,
        limitPerChannel: Int
    ): Map<String, List<Programme>> {
        val out = HashMap<String, MutableList<Programme>>()
        if (channelIds.isEmpty() || limitPerChannel <= 0) return out
        val wanted = channelIds.toHashSet()
        val stopBound = now + 24L * 60L * 60L * 1000L
        val db = readableDatabase
        val cursor = db.query(
            "programmes",
            arrayOf("channel_id", "start_ms", "stop_ms", "title", "description"),
            "playlist_id=? AND start_ms>? AND start_ms<?",
            arrayOf(playlistId, now.toString(), stopBound.toString()),
            null, null, "channel_id, start_ms"
        )
        cursor.use {
            while (it.moveToNext()) {
                val id = it.getString(0) ?: continue
                if (!wanted.contains(id)) continue
                val list = out.getOrPut(id) { mutableListOf() }
                if (list.size >= limitPerChannel) continue
                list.add(Programme(id, it.getLong(1), it.getLong(2), it.getString(3) ?: "", it.getString(4) ?: ""))
            }
        }
        return out
    }

    fun count(playlistId: String): Int {

        val db = readableDatabase
        val c = db.rawQuery("SELECT COUNT(*) FROM programmes WHERE playlist_id=?", arrayOf(playlistId))
        c.use { return if (it.moveToFirst()) it.getInt(0) else 0 }
    }

    fun timeRange(playlistId: String): Pair<Long, Long> {
        val db = readableDatabase
        val c = db.rawQuery(
            "SELECT MIN(start_ms), MAX(stop_ms) FROM programmes WHERE playlist_id=?",
            arrayOf(playlistId)
        )
        c.use {
            return if (it.moveToFirst()) Pair(it.getLong(0), it.getLong(1)) else Pair(0L, 0L)
        }
    }

    fun deletePlaylist(playlistId: String) {
        writableDatabase.delete("programmes", "playlist_id=?", arrayOf(playlistId))
    }

    private fun queryOne(where: String, args: Array<String>, order: String): Programme? {
        val db = readableDatabase
        val c = db.query(
            "programmes",
            arrayOf("channel_id", "start_ms", "stop_ms", "title", "description"),
            where, args, null, null, order, "1"
        )
        c.use {
            if (!it.moveToFirst()) return null
            return Programme(it.getString(0), it.getLong(1), it.getLong(2), it.getString(3) ?: "", it.getString(4) ?: "")
        }
    }
}
