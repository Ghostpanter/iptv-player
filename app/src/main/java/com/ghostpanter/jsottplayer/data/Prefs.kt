package com.ghostpanter.jsottplayer.data

import android.content.Context
import android.content.SharedPreferences
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.applicationContext.getSharedPreferences("iptv_player", Context.MODE_PRIVATE)

    fun playlists(): MutableList<Playlist> {
        val raw = sp.getString(KEY_PLAYLISTS, "[]") ?: "[]"
        val arr = JSONArray(raw)
        val out = mutableListOf<Playlist>()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                Playlist(
                    id = o.optString("id"),
                    name = o.optString("name"),
                    baseUrl = o.optString("baseUrl"),
                    m3uUrl = o.optString("m3uUrl"),
                    epgUrl = o.optString("epgUrl"),
                    apiKey = o.optString("apiKey"),
                    localM3u = o.optString("localM3u"),
                    localEpg = o.optString("localEpg")
                )
            )
        }
        return out
    }

    fun savePlaylists(list: List<Playlist>) {
        val arr = JSONArray()
        list.forEach { p ->
            arr.put(
                JSONObject()
                    .put("id", p.id)
                    .put("name", p.name)
                    .put("baseUrl", p.baseUrl)
                    .put("m3uUrl", p.m3uUrl)
                    .put("epgUrl", p.epgUrl)
                    .put("apiKey", p.apiKey)
                    .put("localM3u", p.localM3u)
                    .put("localEpg", p.localEpg)
            )
        }
        sp.edit().putString(KEY_PLAYLISTS, arr.toString()).apply()
    }

    fun upsertPlaylist(playlist: Playlist): Playlist {
        val list = playlists()
        val idx = list.indexOfFirst { it.id == playlist.id }
        if (idx >= 0) list[idx] = playlist else list.add(playlist)
        savePlaylists(list)
        if (currentPlaylistId().isEmpty()) setCurrentPlaylistId(playlist.id)
        return playlist
    }

    fun deletePlaylist(id: String) {
        val list = playlists().filter { it.id != id }
        savePlaylists(list)
        if (currentPlaylistId() == id) {
            setCurrentPlaylistId(list.firstOrNull()?.id ?: "")
        }
        val fav = favorites().toMutableSet()
        fav.removeAll { it.startsWith("$id::") }
        saveFavorites(fav)
    }

    fun currentPlaylistId(): String = sp.getString(KEY_CURRENT, "") ?: ""

    fun setCurrentPlaylistId(id: String) {
        sp.edit().putString(KEY_CURRENT, id).apply()
    }

    fun currentPlaylist(): Playlist? {
        val id = currentPlaylistId()
        return playlists().firstOrNull { it.id == id } ?: playlists().firstOrNull()
    }

    fun lastChannelKey(playlistId: String): String =
        sp.getString(KEY_LAST_CHANNEL + playlistId, "") ?: ""

    fun setLastChannelKey(playlistId: String, key: String) {
        // commit(): a tiny write, but it must survive the app being killed right after a zap.
        sp.edit().putString(KEY_LAST_CHANNEL + playlistId, key).commit()
    }

    fun lastRefreshMs(playlistId: String): Long = sp.getLong(KEY_LAST_REFRESH + playlistId, 0L)

    fun setLastRefreshMs(playlistId: String, ms: Long) {
        sp.edit().putLong(KEY_LAST_REFRESH + playlistId, ms).apply()
    }

    fun decoderMode(): DecoderMode {
        return try {
            DecoderMode.valueOf(sp.getString(KEY_DECODER, DecoderMode.AUTO.name) ?: DecoderMode.AUTO.name)
        } catch (_: Exception) {
            DecoderMode.AUTO
        }
    }

    fun setDecoderMode(mode: DecoderMode) {
        sp.edit().putString(KEY_DECODER, mode.name).apply()
    }

    fun playbackTimeoutSec(): Int = sp.getInt(KEY_TIMEOUT, 15).coerceIn(5, 120)

    fun setPlaybackTimeoutSec(sec: Int) {
        sp.edit().putInt(KEY_TIMEOUT, sec.coerceIn(5, 120)).apply()
    }

    /** Menu backing darkness in percent (0..90, steps of 5), default 5. */
    fun menuBackingPercent(): Int {
        val v = sp.getInt(KEY_MENU_BACKING, DEFAULT_MENU_BACKING)
        return ((v.coerceIn(0, 90) + 2) / 5) * 5
    }

    fun setMenuBackingPercent(percent: Int) {
        sp.edit().putInt(KEY_MENU_BACKING, ((percent.coerceIn(0, 90) + 2) / 5) * 5).apply()
    }

    fun epgDays(): Int = sp.getInt(KEY_EPG_DAYS, 2).coerceIn(1, 14)

    fun setEpgDays(days: Int) {
        sp.edit().putInt(KEY_EPG_DAYS, days.coerceIn(1, 14)).apply()
    }

    fun favorites(): MutableSet<String> {
        return sp.getStringSet(KEY_FAV, emptySet())?.toMutableSet() ?: mutableSetOf()
    }

    fun isFavorite(key: String): Boolean = favorites().contains(key)

    fun toggleFavorite(key: String): Boolean {
        val set = favorites()
        val added = if (set.contains(key)) {
            set.remove(key)
            false
        } else {
            set.add(key)
            true
        }
        saveFavorites(set)
        return added
    }

    private fun saveFavorites(set: Set<String>) {
        sp.edit().putStringSet(KEY_FAV, set.toSet()).apply()
    }

    fun history(): List<String> {
        val raw = sp.getString(KEY_HISTORY, "[]") ?: "[]"
        val arr = JSONArray(raw)
        return (0 until arr.length()).map { arr.getString(it) }
    }

    fun addHistory(key: String) {
        val list = history().toMutableList()
        list.remove(key)
        list.add(0, key)
        while (list.size > 50) list.removeAt(list.size - 1)
        val arr = JSONArray()
        list.forEach { arr.put(it) }
        sp.edit().putString(KEY_HISTORY, arr.toString()).apply()
    }

    companion object {
        private const val KEY_PLAYLISTS = "playlists"
        private const val KEY_CURRENT = "current_playlist"
        private const val KEY_LAST_CHANNEL = "last_channel_"
        private const val KEY_LAST_REFRESH = "last_refresh_"
        private const val KEY_DECODER = "decoder"
        private const val KEY_TIMEOUT = "timeout_sec"
        private const val KEY_EPG_DAYS = "epg_days"
        private const val KEY_MENU_BACKING = "menu_backing_pct"
        const val DEFAULT_MENU_BACKING = 5
        private const val KEY_FAV = "favorites"
        private const val KEY_HISTORY = "history"

        fun newId(): String = UUID.randomUUID().toString()
    }
}
