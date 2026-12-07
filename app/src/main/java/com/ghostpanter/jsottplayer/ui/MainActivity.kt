package com.ghostpanter.jsottplayer.ui

import com.ghostpanter.jsottplayer.util.SafeArea
import com.ghostpanter.jsottplayer.util.Urls
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.KeyEvent
import android.view.View
import android.widget.EditText
import android.widget.ImageButton
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.ghostpanter.jsottplayer.PlayerApp
import com.ghostpanter.jsottplayer.R
import com.ghostpanter.jsottplayer.data.Channel
import com.ghostpanter.jsottplayer.data.NowNext
import com.ghostpanter.jsottplayer.data.Playlist
import com.ghostpanter.jsottplayer.util.HttpGateway
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class MainActivity : AppCompatActivity() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var catalog: com.ghostpanter.jsottplayer.data.CatalogRepository
    private lateinit var groupList: RecyclerView
    private lateinit var channelList: RecyclerView
    private lateinit var searchInput: EditText
    private lateinit var statusView: TextView
    private lateinit var emptyView: TextView
    private lateinit var progressView: ProgressBar
    private lateinit var titleView: TextView
    private var clockBinder: ClockBinder? = null
    private lateinit var groupAdapter: GroupAdapter
    private lateinit var channelAdapter: ChannelAdapter

    private var playlist: Playlist? = null
    private var allChannels: List<Channel> = emptyList()
    private var selectedGroup = GroupAdapter.GROUP_ALL
    private var query = ""
    private var refreshJob: Job? = null
    private var pendingAutoplay = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        catalog = PlayerApp.instance.catalog
        if (catalog.prefs.playlists().isEmpty()) {
            startActivity(Intent(this, SetupActivity::class.java).putExtra(SetupActivity.EXTRA_FIRST, true))
            finish()
            return
        }
        setContentView(R.layout.activity_main)
        SafeArea.apply(this)
        titleView = findViewById(R.id.titleView)
        clockBinder = ClockBinder(findViewById(R.id.clockTime), findViewById(R.id.clockDate)).also { it.start() }
        searchInput = findViewById(R.id.searchInput)
        statusView = findViewById(R.id.statusView)
        emptyView = findViewById(R.id.emptyView)
        progressView = findViewById(R.id.progressView)
        groupList = findViewById(R.id.groupList)
        channelList = findViewById(R.id.channelList)

        groupAdapter = GroupAdapter(
            onClick = { selectGroup(it.id, playFirst = false) },
            onFocused = { /* highlight only; OK/click selects */ }
        )
        channelAdapter = ChannelAdapter(
            logoLookup = { url -> catalog.logoFile(url) },
            isFavorite = { key ->
                val p = playlist ?: return@ChannelAdapter false
                catalog.prefs.isFavorite(catalog.favKey(p.id, key))
            },
            onPlay = { play(it) },
            onFavorite = { toggleFavorite(it) },
            onFocused = { }
        )

        groupList.layoutManager = LinearLayoutManager(this)
        groupList.adapter = groupAdapter
        channelList.layoutManager = LinearLayoutManager(this)
        channelList.adapter = channelAdapter

        findViewById<ImageButton>(R.id.btnSearch).setOnClickListener { toggleSearch() }
        findViewById<ImageButton>(R.id.btnEpg).setOnClickListener { openEpg() }
        findViewById<ImageButton>(R.id.btnRefresh).setOnClickListener { refresh(manual = true) }
        findViewById<ImageButton>(R.id.btnSettings).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        searchInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: Editable?) {
                query = s?.toString().orEmpty().trim()
                bindChannels()
            }
        })
        channelList.addOnItemTouchListener(object : RecyclerView.SimpleOnItemTouchListener() {})

        if (savedInstanceState == null && !intent.getBooleanExtra(EXTRA_NO_AUTOPLAY, false)) {
            startAutoplay()
        }
    }

    /**
     * Launch straight into playback of the last channel. This activity stays underneath so Back
     * from the player lands on the channel list; a second Back exits.
     */
    private fun startAutoplay() {
        val p = catalog.prefs.currentPlaylist() ?: return
        val cached = catalog.loadChannels(p.id)
        if (cached.isEmpty()) {
            // Nothing cached yet: show the list, refresh, then start playing once channels arrive.
            pendingAutoplay = true
            return
        }
        playResume(p.id, cached)
        // Refresh quietly in the background (cached data already plays); skip if very recent.
        val age = System.currentTimeMillis() - catalog.prefs.lastRefreshMs(p.id)
        if (age > AUTO_REFRESH_MIN_AGE_MS || age < 0) {
            handler.post { refresh(manual = false) }
        }
    }

    private fun playResume(playlistId: String, channels: List<Channel>) {
        if (channels.isEmpty()) return
        val last = catalog.prefs.lastChannelKey(playlistId)
        val start = channels.firstOrNull { it.key == last } ?: channels.first()
        startActivity(PlayerActivity.intent(this, playlistId, start.key, channels.map { it.key }))
    }

    override fun onResume() {
        super.onResume()
        if (catalog.prefs.playlists().isEmpty()) {
            startActivity(Intent(this, SetupActivity::class.java).putExtra(SetupActivity.EXTRA_FIRST, true))
            finish()
            return
        }
        reloadFromCache()
        if (allChannels.isEmpty() && refreshJob?.isActive != true) refresh(manual = false)
    }

    override fun onDestroy() {
        super.onDestroy()
        clockBinder?.stop()
        scope.cancel()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        when (keyCode) {
            KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_INFO -> {
                openEpg()
                return true
            }
            KeyEvent.KEYCODE_SEARCH, KeyEvent.KEYCODE_SLASH, KeyEvent.KEYCODE_F -> {
                if (keyCode != KeyEvent.KEYCODE_F || searchInput.hasFocus() || currentFocus is EditText) {
                    toggleSearch()
                    return true
                }
            }
            KeyEvent.KEYCODE_R -> {
                if (!searchInput.hasFocus()) {
                    refresh(manual = true)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun reloadFromCache() {
        playlist = catalog.prefs.currentPlaylist()
        val p = playlist ?: return
        titleView.text = getString(R.string.app_name) + " · " + Urls.maskText(p.name)
        allChannels = catalog.loadChannels(p.id)
        bindGroups()
        bindChannels()
        restoreLastFocus()
    }

    private fun bindGroups() {
        val p = playlist ?: return
        val groups = catalog.groups(allChannels)
        val favCount = allChannels.count { catalog.prefs.isFavorite(catalog.favKey(p.id, it.key)) }
        val historyKeys = catalog.prefs.history()
            .filter { it.startsWith(p.id + "::") }
            .map { it.substring((p.id + "::").length) }
            .toSet()
        val recentCount = allChannels.count { historyKeys.contains(it.key) }
        val items = mutableListOf(
            GroupItem(GroupAdapter.GROUP_ALL, getString(R.string.group_all), allChannels.size),
            GroupItem(GroupAdapter.GROUP_FAV, getString(R.string.group_favorites), favCount),
            GroupItem(GroupAdapter.GROUP_RECENT, getString(R.string.group_recent), recentCount)
        )
        groups.forEach { g ->
            items.add(GroupItem(g, g, allChannels.count { it.group == g }))
        }
        if (items.none { it.id == selectedGroup }) selectedGroup = GroupAdapter.GROUP_ALL
        groupAdapter.selectedId = selectedGroup
        groupAdapter.submit(items)
    }

    private fun bindChannels() {
        val p = playlist ?: return
        val list = visibleChannels()
        emptyView.visibility = if (list.isEmpty()) View.VISIBLE else View.GONE
        emptyView.setText(
            when {
                allChannels.isEmpty() -> R.string.no_channels
                selectedGroup == GroupAdapter.GROUP_FAV -> R.string.no_favorites
                selectedGroup == GroupAdapter.GROUP_RECENT -> R.string.no_recent
                else -> R.string.empty_group
            }
        )
        channelAdapter.submit(list, emptyMap())
        if (list.isNotEmpty()) {
            scope.launch {
                val info = withContext(Dispatchers.IO) { catalog.nowNextBatch(p.id, list) }
                if (channelAdapter.items() === list || channelAdapter.items() == list) {
                    channelAdapter.updateNowNext(info)
                } else {
                    channelAdapter.updateNowNext(info)
                }
            }
        }
    }

    private fun visibleChannels(): List<Channel> {
        val p = playlist ?: return emptyList()
        var list = when (selectedGroup) {
            GroupAdapter.GROUP_ALL -> allChannels
            GroupAdapter.GROUP_FAV -> allChannels.filter {
                catalog.prefs.isFavorite(catalog.favKey(p.id, it.key))
            }
            GroupAdapter.GROUP_RECENT -> {
                val keys = catalog.prefs.history()
                    .filter { it.startsWith(p.id + "::") }
                    .map { it.substring((p.id + "::").length) }
                val map = allChannels.associateBy { it.key }
                keys.mapNotNull { map[it] }
            }
            else -> allChannels.filter { it.group == selectedGroup }
        }
        if (query.isNotEmpty()) {
            val q = query.lowercase()
            list = list.filter {
                it.name.lowercase().contains(q) ||
                    it.tvgName.lowercase().contains(q) ||
                    it.group.lowercase().contains(q)
            }
        }
        return list
    }

    private fun selectGroup(id: String, playFirst: Boolean) {
        selectedGroup = id
        groupAdapter.selectedId = id
        bindChannels()
        if (playFirst && channelAdapter.items().isNotEmpty()) {
            play(channelAdapter.items().first())
        }
    }

    private fun restoreLastFocus() {
        val p = playlist ?: return
        val last = catalog.prefs.lastChannelKey(p.id)
        if (last.isBlank()) return
        val idx = channelAdapter.items().indexOfFirst { it.key == last }
        if (idx >= 0) channelList.scrollToPosition(idx)
    }

    private fun play(channel: Channel) {
        val p = playlist ?: return
        val list = ArrayList(channelAdapter.items().ifEmpty { allChannels })
        startActivity(
            PlayerActivity.intent(this, p.id, channel.key, list.map { it.key })
        )
    }

    private fun toggleFavorite(channel: Channel) {
        val p = playlist ?: return
        val added = catalog.prefs.toggleFavorite(catalog.favKey(p.id, channel.key))
        Toast.makeText(
            this,
            if (added) R.string.added_favorite else R.string.removed_favorite,
            Toast.LENGTH_SHORT
        ).show()
        bindGroups()
        bindChannels()
    }

    private fun toggleSearch() {
        if (searchInput.visibility == View.VISIBLE) {
            searchInput.setText("")
            searchInput.visibility = View.GONE
            query = ""
            bindChannels()
        } else {
            searchInput.visibility = View.VISIBLE
            searchInput.requestFocus()
        }
    }

    private fun openEpg() {
        val p = playlist ?: return
        if (allChannels.isEmpty()) return
        val last = catalog.prefs.lastChannelKey(p.id).orEmpty()
        val start = if (last.isNotEmpty() && allChannels.any { it.key == last }) last else allChannels.first().key
        val keys = allChannels.map { it.key }
        startActivity(PlayerActivity.intent(this, p.id, start, keys, showEpg = true))
    }

    private fun refresh(manual: Boolean) {
        val p = playlist ?: return
        if (refreshJob?.isActive == true) return
        showStatus(getString(R.string.refreshing), true)
        refreshJob = scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { catalog.refresh(p) }
                allChannels = catalog.loadChannels(p.id)
                bindGroups()
                bindChannels()
                if (pendingAutoplay) {
                    pendingAutoplay = false
                    if (allChannels.isNotEmpty()) playResume(p.id, allChannels)
                }
                val msg = if (result.epgError == null) {
                    getString(R.string.refresh_ok, result.channels, result.programmes)
                } else {
                    getString(R.string.refresh_partial, result.channels, humanError(result.epgError))
                }
                showStatus(msg, false)
                if (manual) Toast.makeText(this@MainActivity, msg, Toast.LENGTH_SHORT).show()
                handler.postDelayed({ hideStatusIfIdle() }, 4000)
            } catch (e: Exception) {
                pendingAutoplay = false
                val code = if (e is IllegalArgumentException) e.message.orEmpty() else HttpGateway.describe(e)
                val msg = getString(R.string.refresh_fail, humanError(code))
                showStatus(msg, false)
                // A failed background refresh with a working cache must not nag the viewer.
                if (manual || allChannels.isEmpty()) Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    private fun showStatus(text: String, loading: Boolean) {
        statusView.text = text
        statusView.visibility = View.VISIBLE
        progressView.visibility = if (loading && allChannels.isEmpty()) View.VISIBLE else View.GONE
    }

    private fun hideStatusIfIdle() {
        if (refreshJob?.isActive != true) statusView.visibility = View.GONE
    }

    private fun humanError(code: String): String {
        return when {
            code == "TLS" -> getString(R.string.error_tls)
            code == "TIMEOUT" -> getString(R.string.error_timeout)
            code == "NETWORK" -> getString(R.string.error_network)
            code == "EMPTY" || code.contains("EMPTY") -> getString(R.string.error_empty_m3u)
            code == "NO_URL" -> getString(R.string.setup_required_local)
            code == "LOCAL_MISSING" -> getString(R.string.local_err_missing)
            code == "LOCAL_READ" -> getString(R.string.local_err_read)
            code == "LOCAL_EPG" -> getString(R.string.local_epg_failed)
            code.startsWith("HTTP") -> getString(R.string.error_http, code.removePrefix("HTTP ").toIntOrNull() ?: 0)
            else -> getString(R.string.error_generic)
        }
    }

    companion object {
        const val EXTRA_NO_AUTOPLAY = "no_autoplay"
        private const val AUTO_REFRESH_MIN_AGE_MS = 6L * 60L * 60L * 1000L
    }
}
