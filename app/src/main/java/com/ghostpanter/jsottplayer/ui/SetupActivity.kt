package com.ghostpanter.jsottplayer.ui

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.ghostpanter.jsottplayer.PlayerApp
import com.ghostpanter.jsottplayer.R
import com.ghostpanter.jsottplayer.data.M3uParser
import com.ghostpanter.jsottplayer.data.Playlist
import com.ghostpanter.jsottplayer.data.Prefs
import com.ghostpanter.jsottplayer.util.HttpGateway
import com.ghostpanter.jsottplayer.util.LocalFiles
import com.ghostpanter.jsottplayer.util.SafeArea
import com.ghostpanter.jsottplayer.util.Urls
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SetupActivity : AppCompatActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var editingId: String? = null
    private var firstRun = false

    /** Id used for the private file copies; equals [editingId] when editing. */
    private lateinit var workingId: String
    private var saved = false
    private var localM3uName = ""
    private var localEpgName = ""

    private lateinit var nameInput: EditText
    private lateinit var errorView: TextView
    private lateinit var localM3uLabel: TextView
    private lateinit var localEpgLabel: TextView
    private lateinit var btnClearM3u: Button
    private lateinit var btnClearEpg: Button
    private lateinit var progress: ProgressBar

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_setup)
        SafeArea.apply(this)
        firstRun = intent.getBooleanExtra(EXTRA_FIRST, false)
        editingId = intent.getStringExtra(EXTRA_ID)
        workingId = savedInstanceState?.getString(STATE_WORKING_ID) ?: editingId ?: Prefs.newId()
        localM3uName = savedInstanceState?.getString(STATE_LOCAL_M3U).orEmpty()
        localEpgName = savedInstanceState?.getString(STATE_LOCAL_EPG).orEmpty()

        nameInput = findViewById(R.id.nameInput)
        val baseInput = findViewById<EditText>(R.id.baseInput)
        val apiKeyInput = findViewById<EditText>(R.id.apiKeyInput)
        val m3uInput = findViewById<EditText>(R.id.m3uInput)
        val epgInput = findViewById<EditText>(R.id.epgInput)
        errorView = findViewById(R.id.errorView)
        progress = findViewById(R.id.progressView)
        localM3uLabel = findViewById(R.id.localM3uLabel)
        localEpgLabel = findViewById(R.id.localEpgLabel)
        btnClearM3u = findViewById(R.id.btnClearM3u)
        btnClearEpg = findViewById(R.id.btnClearEpg)
        val btn = findViewById<Button>(R.id.btnConnect)
        val cancel = findViewById<Button>(R.id.btnCancel)

        val catalog = PlayerApp.instance.catalog
        if (!firstRun) {
            cancel.visibility = View.VISIBLE
            cancel.setOnClickListener { finish() }
        }
        if (savedInstanceState == null) {
            editingId?.let { id ->
                catalog.prefs.playlists().firstOrNull { it.id == id }?.let { p ->
                    nameInput.setText(p.name)
                    baseInput.setText(p.baseUrl)
                    apiKeyInput.setText(p.apiKey)
                    m3uInput.setText(p.m3uUrl)
                    epgInput.setText(p.epgUrl)
                    localM3uName = p.localM3u
                    localEpgName = p.localEpg
                    btn.setText(R.string.action_save)
                }
            }
        } else {
            editingId?.let { btn.setText(R.string.action_save) }
        }
        updateLocalLabels()

        findViewById<Button>(R.id.btnImportM3u).setOnClickListener { pickFile(REQ_M3U) }
        findViewById<Button>(R.id.btnImportEpg).setOnClickListener { pickFile(REQ_EPG) }
        btnClearM3u.setOnClickListener {
            localM3uName = ""
            updateLocalLabels()
        }
        btnClearEpg.setOnClickListener {
            localEpgName = ""
            updateLocalLabels()
        }

        btn.setOnClickListener {
            val name = nameInput.text.toString().trim().ifBlank {
                if (localM3uName.isNotBlank()) LocalFiles.baseName(localM3uName) else getString(R.string.setup_name_default)
            }
            val base = baseInput.text.toString().trim()
            val m3u = m3uInput.text.toString().trim()
            val epg = epgInput.text.toString().trim()
            val key = apiKeyInput.text.toString().trim()
            val hasLocal = localM3uName.isNotBlank()
            if (!hasLocal && base.isBlank() && m3u.isBlank()) {
                showError(getString(R.string.setup_required_local))
                return@setOnClickListener
            }
            if (!hasLocal && base.isNotBlank() && !Urls.looksLikeHttp(base)) {
                showError(getString(R.string.setup_required))
                return@setOnClickListener
            }
            if (!hasLocal && m3u.isNotBlank() && !Urls.looksLikeHttp(m3u)) {
                showError(getString(R.string.setup_required))
                return@setOnClickListener
            }
            val playlist = Playlist(
                id = workingId,
                name = name,
                baseUrl = base,
                m3uUrl = m3u,
                epgUrl = epg,
                apiKey = key,
                localM3u = localM3uName,
                localEpg = localEpgName
            )
            errorView.visibility = View.GONE
            progress.visibility = View.VISIBLE
            btn.isEnabled = false
            scope.launch {
                try {
                    val result = withContext(Dispatchers.IO) {
                        if (localM3uName.isBlank()) LocalFiles.m3uFile(this@SetupActivity, playlist.id).delete()
                        if (localEpgName.isBlank()) LocalFiles.epgFile(this@SetupActivity, playlist.id).delete()
                        catalog.prefs.upsertPlaylist(playlist)
                        catalog.prefs.setCurrentPlaylistId(playlist.id)
                        saved = true
                        catalog.refresh(playlist)
                    }
                    val msg = if (result.epgError == null) {
                        getString(R.string.refresh_ok, result.channels, result.programmes)
                    } else {
                        getString(R.string.refresh_partial, result.channels, describeCode(result.epgError))
                    }
                    Toast.makeText(this@SetupActivity, msg, Toast.LENGTH_LONG).show()
                    if (firstRun) {
                        startActivity(Intent(this@SetupActivity, MainActivity::class.java))
                    }
                    finish()
                } catch (e: Exception) {
                    showError(describe(e))
                    btn.isEnabled = true
                    progress.visibility = View.GONE
                }
            }
        }

        if (savedInstanceState == null) {
            when (intent.getStringExtra(EXTRA_PICK)) {
                "m3u" -> pickFile(REQ_M3U)
                "epg" -> pickFile(REQ_EPG)
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_WORKING_ID, workingId)
        outState.putString(STATE_LOCAL_M3U, localM3uName)
        outState.putString(STATE_LOCAL_EPG, localEpgName)
    }

    private fun showError(text: String) {
        errorView.visibility = View.VISIBLE
        errorView.text = text
    }

    private fun updateLocalLabels() {
        if (localM3uName.isBlank()) {
            localM3uLabel.setText(R.string.local_none)
            btnClearM3u.visibility = View.GONE
        } else {
            localM3uLabel.text = getString(R.string.local_file_label, Urls.maskText(localM3uName))
            btnClearM3u.visibility = View.VISIBLE
        }
        if (localEpgName.isBlank()) {
            localEpgLabel.setText(R.string.local_none)
            btnClearEpg.visibility = View.GONE
        } else {
            localEpgLabel.text = getString(R.string.local_epg_label, Urls.maskText(localEpgName))
            btnClearEpg.visibility = View.VISIBLE
        }
    }

    /**
     * ACTION_OPEN_DOCUMENT (API 19+) with an ACTION_GET_CONTENT fallback. The mime list is
     * deliberately wide, with a wildcard, because file managers often mislabel .m3u files.
     */
    @Suppress("DEPRECATION")
    private fun pickFile(request: Int) {
        val types = arrayOf(
            "text/plain", "audio/x-mpegurl", "application/vnd.apple.mpegurl", "application/x-mpegurl",
            "application/octet-stream", "text/xml", "application/xml", "application/gzip",
            "application/x-gzip", "*/*"
        )
        val open = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, types)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION)
        try {
            startActivityForResult(open, request)
            return
        } catch (_: ActivityNotFoundException) {
        } catch (_: SecurityException) {
        }
        val get = Intent(Intent.ACTION_GET_CONTENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, types)
        try {
            startActivityForResult(get, request)
        } catch (_: ActivityNotFoundException) {
            showError(getString(R.string.local_err_no_picker))
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        if (requestCode != REQ_M3U && requestCode != REQ_EPG) return
        // Best effort: the private copy below is what we actually depend on.
        try {
            val flags = data.flags and (Intent.FLAG_GRANT_READ_URI_PERMISSION)
            contentResolver.takePersistableUriPermission(uri, flags or Intent.FLAG_GRANT_READ_URI_PERMISSION)
        } catch (_: Exception) {
        }
        importFile(requestCode, uri)
    }

    private fun importFile(request: Int, uri: Uri) {
        errorView.visibility = View.GONE
        progress.visibility = View.VISIBLE
        val app = applicationContext
        val id = workingId
        scope.launch {
            try {
                val fileName = withContext(Dispatchers.IO) { LocalFiles.displayName(app, uri) }
                if (request == REQ_M3U) {
                    val count = withContext(Dispatchers.IO) {
                        val dest = LocalFiles.m3uFile(app, id)
                        LocalFiles.copyTo(app, uri, dest, LocalFiles.MAX_M3U_BYTES)
                        val tmp = java.io.File(dest.parentFile, dest.name + ".tmp")
                        val parsed = try {
                            M3uParser.parse(LocalFiles.readPlaylistText(tmp))
                        } catch (_: Exception) {
                            null
                        }
                        if (parsed == null || parsed.channels.isEmpty()) {
                            LocalFiles.discard(dest)
                            throw LocalFiles.ImportException("LOCAL_INVALID_M3U")
                        }
                        LocalFiles.commit(dest)
                        parsed.channels.size
                    }
                    localM3uName = fileName
                    if (nameInput.text.toString().isBlank()) nameInput.setText(LocalFiles.baseName(fileName))
                    updateLocalLabels()
                    Toast.makeText(this@SetupActivity, getString(R.string.local_import_ok_m3u, count), Toast.LENGTH_SHORT).show()
                } else {
                    withContext(Dispatchers.IO) {
                        val dest = LocalFiles.epgFile(app, id)
                        LocalFiles.copyTo(app, uri, dest, LocalFiles.MAX_EPG_BYTES)
                        val tmp = java.io.File(dest.parentFile, dest.name + ".tmp")
                        if (!LocalFiles.looksLikeXmltv(tmp)) {
                            LocalFiles.discard(dest)
                            throw LocalFiles.ImportException("LOCAL_INVALID_EPG")
                        }
                        LocalFiles.commit(dest)
                    }
                    localEpgName = fileName
                    updateLocalLabels()
                    Toast.makeText(this@SetupActivity, R.string.local_import_ok_epg, Toast.LENGTH_SHORT).show()
                }
            } catch (e: LocalFiles.ImportException) {
                showError(describeCode(e.code))
            } catch (e: Exception) {
                showError(getString(R.string.local_err_read))
            } finally {
                progress.visibility = View.GONE
            }
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        if (firstRun && PlayerApp.instance.catalog.prefs.playlists().isEmpty()) {
            finishAffinity()
            return
        }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
        // A brand-new playlist that was never saved must not leave imported files behind.
        if (!saved && editingId == null && isFinishing) {
            LocalFiles.deleteAll(applicationContext, workingId)
        }
    }

    private fun describe(e: Exception): String {
        val code = if (e is IllegalArgumentException) e.message.orEmpty() else HttpGateway.describe(e)
        return describeCode(code)
    }

    private fun describeCode(code: String): String {
        return when (code) {
            "TLS" -> getString(R.string.error_tls)
            "TIMEOUT" -> getString(R.string.error_timeout)
            "NETWORK" -> getString(R.string.error_network)
            "EMPTY" -> getString(R.string.error_empty_m3u)
            "NO_URL" -> getString(R.string.setup_required_local)
            "LOCAL_MISSING" -> getString(R.string.local_err_missing)
            "LOCAL_READ" -> getString(R.string.local_err_read)
            "LOCAL_EMPTY" -> getString(R.string.local_err_empty)
            "LOCAL_TOO_BIG" -> getString(R.string.local_err_big)
            "LOCAL_INVALID_M3U" -> getString(R.string.local_err_invalid_m3u)
            "LOCAL_INVALID_EPG" -> getString(R.string.local_err_invalid_epg)
            "LOCAL_EPG" -> getString(R.string.local_epg_failed)
            else -> if (code.startsWith("HTTP")) {
                getString(R.string.error_http, code.removePrefix("HTTP ").trim().toIntOrNull() ?: 0)
            } else getString(R.string.refresh_fail, getString(R.string.error_generic))
        }
    }

    companion object {
        const val EXTRA_FIRST = "first"
        const val EXTRA_ID = "playlist_id"
        const val EXTRA_PICK = "pick"
        private const val REQ_M3U = 7101
        private const val REQ_EPG = 7102
        private const val STATE_WORKING_ID = "working_id"
        private const val STATE_LOCAL_M3U = "local_m3u"
        private const val STATE_LOCAL_EPG = "local_epg"
    }
}
