package com.ghostpanter.jsottplayer.player

import android.net.Uri
import android.os.SystemClock
import android.util.Log
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors

/**
 * Pre-resolves playlist /play redirects and warms DNS + keep-alive so the next
 * zap does not wait on the first 302 hop. Client-side only; short TTL.
 */
object StreamUrlCache {
    private const val TAG = "StreamUrlCache"
    private const val TTL_MS = 60_000L
    private const val CONNECT_MS = 4_000
    private const val READ_MS = 4_000

    private data class Entry(val resolved: String, val untilElapsed: Long)

    private val cache = ConcurrentHashMap<String, Entry>()
    private val executor: ExecutorService = Executors.newFixedThreadPool(2)

    fun peek(original: String): String {
        val e = cache[original] ?: return original
        if (e.untilElapsed < SystemClock.elapsedRealtime()) {
            cache.remove(original, e)
            return original
        }
        return e.resolved
    }

    fun resolveSync(original: String): String {
        if (original.isBlank()) return original
        cache[original]?.let { if (it.untilElapsed >= SystemClock.elapsedRealtime()) return it.resolved }
        return try {
            val resolved = follow(original)
            cache[original] = Entry(resolved, SystemClock.elapsedRealtime() + TTL_MS)
            resolved
        } catch (e: Exception) {
            Log.d(TAG, "resolve failed: ${e.message}")
            original
        }
    }

    /** Fire-and-forget resolve + tiny body read to keep the socket warm. */
    fun warmAsync(urls: List<String>) {
        val uniq = urls.filter { it.isNotBlank() }.distinct().take(6)
        for (u in uniq) {
            executor.execute {
                try {
                    val resolved = resolveSync(u)
                    warmHost(resolved)
                } catch (_: Exception) {
                }
            }
        }
    }

    /** DNS warm only: never re-request the final stream URL (tokens may be single use). */
    private fun warmHost(url: String) {
        try {
            val host = Uri.parse(url).host ?: return
            InetAddress.getAllByName(host)
        } catch (_: Exception) {
        }
    }

    /**
     * Follows the playlist /play redirect ONE hop (the 302 to the real stream) without
     * requesting the target, so single-use tokens are not consumed. ExoPlayer follows any
     * remaining hops itself. Returns the original URL when there is no redirect.
     */
    private fun follow(start: String): String {
        var conn: HttpURLConnection? = null
        try {
            conn = (URL(start).openConnection() as HttpURLConnection).apply {
                instanceFollowRedirects = false
                connectTimeout = CONNECT_MS
                readTimeout = READ_MS
                requestMethod = "GET"
                setRequestProperty("User-Agent", PlayerEngine.USER_AGENT)
                setRequestProperty("Connection", "keep-alive")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val loc = conn.getHeaderField("Location")
                if (!loc.isNullOrBlank()) return resolveRelative(start, loc)
            }
            return start
        } finally {
            try {
                conn?.disconnect()
            } catch (_: Exception) {
            }
        }
    }

    private fun resolveRelative(base: String, location: String): String {
        return try {
            URL(URL(base), location).toString()
        } catch (_: Exception) {
            location
        }
    }
}
