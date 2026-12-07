package com.ghostpanter.jsottplayer.util

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.zip.GZIPInputStream

/** Import and read user-supplied playlist / XMLTV files (private copies, API 19 safe). */
object LocalFiles {
    const val MAX_M3U_BYTES = 32L * 1024L * 1024L
    const val MAX_EPG_BYTES = 128L * 1024L * 1024L

    class ImportException(val code: String) : Exception(code)

    fun dir(context: Context): File = File(context.applicationContext.filesDir, "local").also { it.mkdirs() }

    fun m3uFile(context: Context, playlistId: String) = File(dir(context), "$playlistId.m3u")
    fun epgFile(context: Context, playlistId: String) = File(dir(context), "$playlistId.xmltv")

    fun deleteAll(context: Context, playlistId: String) {
        m3uFile(context, playlistId).delete()
        epgFile(context, playlistId).delete()
        File(dir(context), "$playlistId.m3u.tmp").delete()
        File(dir(context), "$playlistId.xmltv.tmp").delete()
    }

    /** Display name from the document provider, falling back to the last path segment. */
    fun displayName(context: Context, uri: Uri): String {
        var name: String? = null
        try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val i = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (i >= 0) name = c.getString(i)
                }
            }
        } catch (_: Exception) {
        }
        if (name.isNullOrBlank()) name = uri.lastPathSegment?.substringAfterLast('/')
        return name?.trim().orEmpty().ifBlank { "本地文件" }
    }

    fun baseName(fileName: String): String {
        val n = fileName.trim()
        val dot = n.lastIndexOf('.')
        return if (dot > 0) n.substring(0, dot) else n
    }

    /** Copy the picked document into [dest] through a temp file; returns bytes copied. */
    fun copyTo(context: Context, uri: Uri, dest: File, maxBytes: Long): Long {
        val tmp = File(dest.parentFile, dest.name + ".tmp")
        tmp.parentFile?.mkdirs()
        var total = 0L
        try {
            val input = context.contentResolver.openInputStream(uri) ?: throw ImportException("LOCAL_READ")
            input.use { ins ->
                FileOutputStream(tmp).use { out ->
                    val buf = ByteArray(32 * 1024)
                    while (true) {
                        val n = ins.read(buf)
                        if (n < 0) break
                        total += n
                        if (total > maxBytes) throw ImportException("LOCAL_TOO_BIG")
                        out.write(buf, 0, n)
                    }
                }
            }
        } catch (e: ImportException) {
            tmp.delete()
            throw e
        } catch (e: Exception) {
            tmp.delete()
            throw ImportException("LOCAL_READ")
        }
        if (total == 0L) {
            tmp.delete()
            throw ImportException("LOCAL_EMPTY")
        }
        return total
    }

    /** Atomically replace [dest] with its ".tmp" sibling (re-import replaces the copy). */
    fun commit(dest: File) {
        val tmp = File(dest.parentFile, dest.name + ".tmp")
        if (!tmp.exists()) return
        if (dest.exists()) dest.delete()
        if (!tmp.renameTo(dest)) {
            tmp.copyTo(dest, overwrite = true)
            tmp.delete()
        }
    }

    fun discard(dest: File) {
        File(dest.parentFile, dest.name + ".tmp").delete()
    }

    /** Read a playlist file as text: UTF-8 (BOM or not), UTF-16 BOM, else GBK/GB18030. */
    fun readPlaylistText(file: File): String {
        val bytes = file.readBytes()
        return decodeText(bytes)
    }

    fun decodeText(bytes: ByteArray): String {
        if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
            return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        }
        if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
            return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        }
        strict(bytes, Charsets.UTF_8)?.let { return it }
        for (name in arrayOf("GB18030", "GBK")) {
            try {
                strict(bytes, Charset.forName(name))?.let { return it }
            } catch (_: Exception) {
            }
        }
        return String(bytes, Charsets.UTF_8)
    }

    private fun strict(bytes: ByteArray, cs: Charset): String? {
        return try {
            cs.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT)
                .decode(ByteBuffer.wrap(bytes))
                .toString()
        } catch (_: CharacterCodingException) {
            null
        }
    }

    /** Open an XMLTV file, transparently un-gzipping (.xml.gz or mislabeled). */
    fun openEpg(file: File): InputStream {
        val raw = java.io.BufferedInputStream(FileInputStream(file), 64 * 1024)
        raw.mark(4)
        val b0 = raw.read()
        val b1 = raw.read()
        raw.reset()
        return if (b0 == 0x1f && b1 == 0x8b) GZIPInputStream(raw, 64 * 1024) else raw
    }

    /** Cheap sanity check: the first bytes must look like XMLTV. */
    fun looksLikeXmltv(file: File): Boolean {
        return try {
            openEpg(file).use { ins ->
                val buf = ByteArray(4096)
                val n = ins.read(buf)
                if (n <= 0) return false
                val head = String(buf, 0, n, Charsets.ISO_8859_1).lowercase()
                head.contains("<tv") || (head.contains("<?xml") && head.contains("programme"))
            }
        } catch (_: Exception) {
            false
        }
    }
}
