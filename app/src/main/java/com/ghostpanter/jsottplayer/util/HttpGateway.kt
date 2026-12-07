package com.ghostpanter.jsottplayer.util

import android.util.Log
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.zip.GZIPInputStream
import javax.net.ssl.SSLHandshakeException

class HttpException(message: String, val code: Int = 0, cause: Throwable? = null) : IOException(message, cause)

object HttpGateway {
    private const val TAG = "HttpGateway"
    private const val USER_AGENT = "IPTVPlayer/1.0 (Linux; Android)"

    fun getStream(url: String, connectTimeoutMs: Int, readTimeoutMs: Int): Pair<HttpURLConnection, InputStream> {
        var current = url
        var redirects = 0
        while (redirects < 8) {
            val conn = open(current, connectTimeoutMs, readTimeoutMs)
            val code = try {
                conn.responseCode
            } catch (e: SSLHandshakeException) {
                conn.disconnect()
                throw HttpException("TLS", cause = e)
            } catch (e: java.net.SocketTimeoutException) {
                conn.disconnect()
                throw HttpException("TIMEOUT", cause = e)
            }
            if (code in 301..308) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) throw HttpException("HTTP $code", code)
                current = resolveRedirect(current, location)
                redirects++
                continue
            }
            if (code !in 200..299) {
                conn.disconnect()
                throw HttpException("HTTP $code", code)
            }
            return conn to decodeStream(conn)
        }
        throw HttpException("HTTP redirect loop")
    }

    fun getBytes(url: String, connectTimeoutMs: Int = 15_000, readTimeoutMs: Int = 60_000): ByteArray {
        val (conn, stream) = getStream(url, connectTimeoutMs, readTimeoutMs)
        try {
            return stream.use { it.readBytesCompat() }
        } finally {
            conn.disconnect()
        }
    }

    fun getText(url: String, connectTimeoutMs: Int = 15_000, readTimeoutMs: Int = 60_000): String {
        return String(getBytes(url, connectTimeoutMs, readTimeoutMs), Charsets.UTF_8)
    }

    fun downloadTo(url: String, file: File, connectTimeoutMs: Int = 15_000, readTimeoutMs: Int = 30_000) {
        val (conn, stream) = getStream(url, connectTimeoutMs, readTimeoutMs)
        try {
            file.parentFile?.mkdirs()
            val tmp = File(file.parentFile, file.name + ".part")
            FileOutputStream(tmp).use { out ->
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val n = stream.read(buf)
                    if (n <= 0) break
                    out.write(buf, 0, n)
                }
            }
            if (file.exists()) file.delete()
            if (!tmp.renameTo(file)) {
                tmp.copyTo(file, overwrite = true)
                tmp.delete()
            }
        } finally {
            try { stream.close() } catch (_: Exception) {}
            conn.disconnect()
        }
    }

    fun describe(error: Throwable): String {
        val root = generateSequence(error) { it.cause }.last()
        return when {
            error is HttpException && error.message == "TLS" -> "TLS"
            error is HttpException && error.message == "TIMEOUT" -> "TIMEOUT"
            error is HttpException && error.code > 0 -> "HTTP ${error.code}"
            root is SSLHandshakeException -> "TLS"
            root is java.net.SocketTimeoutException -> "TIMEOUT"
            root is java.net.UnknownHostException -> "NETWORK"
            root is java.net.ConnectException -> "NETWORK"
            // Never surface raw exception text: it can contain the server host or IP.
            else -> "ERROR"
        }
    }

    private fun open(url: String, connectTimeoutMs: Int, readTimeoutMs: Int): HttpURLConnection {
        Log.d(TAG, "GET " + Urls.maskText(url))
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = connectTimeoutMs
        conn.readTimeout = readTimeoutMs
        conn.instanceFollowRedirects = false
        conn.useCaches = true
        conn.setRequestProperty("User-Agent", USER_AGENT)
        conn.setRequestProperty("Accept", "*/*")
        conn.setRequestProperty("Accept-Encoding", "gzip")
        conn.connect()
        return conn
    }

    private fun decodeStream(conn: HttpURLConnection): InputStream {
        val raw = BufferedInputStream(conn.inputStream)
        val encoding = (conn.contentEncoding ?: "").lowercase()
        val type = (conn.contentType ?: "").lowercase()
        raw.mark(4)
        val magic = ByteArray(2)
        val n = raw.read(magic)
        raw.reset()
        val gzipMagic = n == 2 && magic[0] == 0x1f.toByte() && magic[1] == 0x8b.toByte()
        return if (encoding.contains("gzip") || type.contains("gzip") || gzipMagic) {
            GZIPInputStream(raw)
        } else {
            raw
        }
    }

    private fun resolveRedirect(current: String, location: String): String {
        return if (location.startsWith("http://") || location.startsWith("https://")) {
            location
        } else {
            URL(URL(current), location).toString()
        }
    }

    private fun InputStream.readBytesCompat(): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(16 * 1024)
        while (true) {
            val n = read(buf)
            if (n <= 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }
}
