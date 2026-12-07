package com.ghostpanter.jsottplayer.data

import android.content.Context
import android.util.Log
import com.ghostpanter.jsottplayer.util.HttpGateway
import com.ghostpanter.jsottplayer.util.LocalFiles
import com.ghostpanter.jsottplayer.util.Urls
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.File
import java.util.concurrent.ConcurrentHashMap

class CatalogRepository(context: Context) {
    private val app = context.applicationContext
    val prefs = Prefs(app)
    val epg = EpgDb(app)
    private val channelCache = ConcurrentHashMap<String, List<Channel>>()
    private val logoDir = File(app.cacheDir, "logos")

    fun loadChannels(playlistId: String): List<Channel> {
        channelCache[playlistId]?.let { return it }
        val file = channelsFile(playlistId)
        if (!file.exists()) return emptyList()
        return try {
            val list = readChannels(file)
            channelCache[playlistId] = list
            list
        } catch (e: Exception) {
            Log.w(TAG, "load channels", e)
            emptyList()
        }
    }

    fun channelByKey(playlistId: String, key: String): Channel? =
        loadChannels(playlistId).firstOrNull { it.key == key }

    fun groups(channels: List<Channel>): List<String> {
        val seen = LinkedHashSet<String>()
        channels.forEach { seen.add(it.group.ifBlank { "其他" }) }
        return seen.toList()
    }

    fun refresh(playlist: Playlist): RefreshResult {
        val text = if (playlist.isLocal) {
            val f = LocalFiles.m3uFile(app, playlist.id)
            if (!f.exists() || f.length() == 0L) throw IllegalArgumentException("LOCAL_MISSING")
            try {
                LocalFiles.readPlaylistText(f)
            } catch (e: Exception) {
                throw IllegalArgumentException("LOCAL_READ")
            }
        } else {
            val m3uUrl = Urls.resolveM3u(playlist.baseUrl, playlist.m3uUrl, playlist.apiKey)
                ?: throw IllegalArgumentException("NO_URL")
            HttpGateway.getText(m3uUrl, 15_000, 60_000)
        }
        val parsed = M3uParser.parse(text)
        if (parsed.channels.isEmpty()) throw IllegalArgumentException("EMPTY")
        val unique = dedupe(parsed.channels)
        writeChannels(channelsFile(playlist.id), unique)
        channelCache[playlist.id] = unique

        var programmes = 0
        var epgError: String? = null
        val localEpg = LocalFiles.epgFile(app, playlist.id)
        val useLocalEpg = playlist.localEpg.isNotBlank() && localEpg.exists() && localEpg.length() > 0L
        val remoteEpgUrl = if (playlist.isLocal) {
            // A local playlist has no base URL; only an explicit EPG URL or the file header can supply one.
            playlist.epgUrl.trim().takeIf { it.isNotEmpty() }?.let { Urls.withApiKey(it, playlist.apiKey) }
                ?: parsed.epgUrl?.takeIf { Urls.looksLikeHttp(it) }
        } else {
            Urls.resolveEpg(playlist.baseUrl, playlist.epgUrl, playlist.apiKey)
                ?: parsed.epgUrl?.let { Urls.withApiKey(it, playlist.apiKey) }
        }
        if (useLocalEpg || !remoteEpgUrl.isNullOrBlank()) {
            try {
                val batch = ArrayList<Programme>(512)
                if (useLocalEpg) {
                    LocalFiles.openEpg(localEpg).use { ins ->
                        XmltvParser.parse(ins) { p -> batch.add(p) }
                    }
                } else {
                    val bytes = HttpGateway.getBytes(remoteEpgUrl!!, 15_000, 90_000)
                    XmltvParser.parse(ByteArrayInputStream(bytes)) { p -> batch.add(p) }
                }
                programmes = epg.replaceAll(playlist.id, batch.asSequence())
                Log.i(TAG, "EPG imported $programmes programmes")
            } catch (e: Exception) {
                Log.w(TAG, "EPG refresh failed", e)
                epgError = if (useLocalEpg) "LOCAL_EPG" else HttpGateway.describe(e)
            }
        }
        prefs.setLastRefreshMs(playlist.id, System.currentTimeMillis())
        prefetchLogos(unique)
        return RefreshResult(unique.size, programmes, epgError)
    }

    fun nowNext(playlistId: String, channel: Channel, now: Long = System.currentTimeMillis()): NowNext {
        val ids = epgIds(channel)
        for (id in ids) {
            val nn = epg.nowNext(playlistId, id, now)
            if (nn.now != null || nn.next != null) return nn
        }
        return NowNext(null, null)
    }

    fun nowNextBatch(playlistId: String, channels: List<Channel>, now: Long = System.currentTimeMillis()): Map<String, NowNext> {
        val ids = LinkedHashSet<String>()
        val keyToIds = HashMap<String, List<String>>()
        channels.forEach { ch ->
            val list = epgIds(ch)
            keyToIds[ch.key] = list
            ids.addAll(list)
        }
        val raw = epg.nowNextBatch(playlistId, ids, now)
        val out = HashMap<String, NowNext>()
        keyToIds.forEach { (key, list) ->
            var found = NowNext(null, null)
            for (id in list) {
                val nn = raw[id]
                if (nn != null && (nn.now != null || nn.next != null)) {
                    found = nn
                    break
                }
            }
            out[key] = found
        }
        return out
    }

    fun upcoming(
        playlistId: String,
        channel: Channel,
        now: Long = System.currentTimeMillis(),
        limit: Int = 5
    ): List<Programme> {
        val ids = epgIds(channel)
        val raw = epg.upcoming(playlistId, ids, now, limit)
        val merged = ArrayList<Programme>()
        ids.forEach { id -> raw[id]?.let { merged.addAll(it) } }
        return merged.distinctBy { it.startMs to it.title }.sortedBy { it.startMs }.take(limit)
    }

    fun programmesWindow(

        playlistId: String,
        channels: List<Channel>,
        fromMs: Long,
        toMs: Long
    ): Map<String, List<Programme>> {
        val ids = LinkedHashSet<String>()
        val keyToIds = HashMap<String, List<String>>()
        channels.forEach { ch ->
            val list = epgIds(ch)
            keyToIds[ch.key] = list
            ids.addAll(list)
        }
        val raw = epg.window(playlistId, ids.toList(), fromMs, toMs)
        val out = HashMap<String, List<Programme>>()
        keyToIds.forEach { (key, list) ->
            val merged = ArrayList<Programme>()
            list.forEach { id -> raw[id]?.let { merged.addAll(it) } }
            merged.sortBy { it.startMs }
            out[key] = merged
        }
        return out
    }

    fun logoFile(url: String): File? {
        if (url.isBlank()) return null
        val name = Integer.toHexString(url.hashCode()) + ".img"
        val f = File(logoDir, name)
        return if (f.exists() && f.length() > 0) f else null
    }

    fun favKey(playlistId: String, channelKey: String) = "$playlistId::$channelKey"

    fun deletePlaylistData(id: String) {
        channelsFile(id).delete()
        LocalFiles.deleteAll(app, id)
        channelCache.remove(id)
        epg.deletePlaylist(id)
        prefs.deletePlaylist(id)
    }

    private fun prefetchLogos(channels: List<Channel>) {
        val thread = Thread({
            logoDir.mkdirs()
            var n = 0
            for (ch in channels) {
                val url = ch.logoUrl
                if (url.isBlank()) continue
                val dest = File(logoDir, Integer.toHexString(url.hashCode()) + ".img")
                if (dest.exists() && dest.length() > 0) continue
                try {
                    HttpGateway.downloadTo(url, dest, 8_000, 15_000)
                    n++
                } catch (_: Exception) {
                    // Logo fetch is best-effort; missing artwork must not fail refresh.
                }
                if (n >= 80) break // First wave only; remaining logos load on demand.
            }
        }, "logo-prefetch")
        thread.isDaemon = true
        thread.start()
    }

    fun ensureLogo(url: String): File? {
        if (url.isBlank()) return null
        logoDir.mkdirs()
        val dest = File(logoDir, Integer.toHexString(url.hashCode()) + ".img")
        if (dest.exists() && dest.length() > 0) return dest
        return try {
            HttpGateway.downloadTo(url, dest, 8_000, 15_000)
            dest
        } catch (_: Exception) {
            null
        }
    }

    private fun epgIds(channel: Channel): List<String> {
        val out = LinkedHashSet<String>()
        if (channel.tvgId.isNotBlank()) out.add(channel.tvgId)
        if (channel.tvgName.isNotBlank()) out.add(channel.tvgName)
        if (channel.name.isNotBlank()) out.add(channel.name)
        return out.toList()
    }

    private fun dedupe(list: List<Channel>): List<Channel> {
        val seen = HashSet<String>()
        val out = ArrayList<Channel>(list.size)
        list.forEach { ch ->
            val k = ch.key
            var unique = k
            var i = 2
            while (!seen.add(unique)) {
                unique = "$k#$i"
                i++
            }
            out.add(if (unique == k) ch else ch.copy(key = unique))
        }
        return out
    }

    private fun channelsFile(playlistId: String) = File(app.filesDir, "channels_$playlistId.json")

    private fun writeChannels(file: File, channels: List<Channel>) {
        val arr = JSONArray()
        channels.forEach { ch ->
            arr.put(
                JSONObject()
                    .put("key", ch.key)
                    .put("tvgId", ch.tvgId)
                    .put("tvgName", ch.tvgName)
                    .put("name", ch.name)
                    .put("group", ch.group)
                    .put("logoUrl", ch.logoUrl)
                    .put("playUrl", ch.playUrl)
            )
        }
        file.writeText(arr.toString())
    }

    private fun readChannels(file: File): List<Channel> {
        val arr = JSONArray(file.readText())
        val out = ArrayList<Channel>(arr.length())
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            out.add(
                Channel(
                    key = o.optString("key"),
                    tvgId = o.optString("tvgId"),
                    tvgName = o.optString("tvgName"),
                    name = o.optString("name"),
                    group = o.optString("group"),
                    logoUrl = o.optString("logoUrl"),
                    playUrl = o.optString("playUrl")
                )
            )
        }
        return out
    }

    companion object {
        private const val TAG = "Catalog"
    }
}
