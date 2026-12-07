package com.ghostpanter.jsottplayer.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import com.ghostpanter.jsottplayer.BuildConfig
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.bumptech.glide.Glide
import com.ghostpanter.jsottplayer.PlayerApp
import com.ghostpanter.jsottplayer.R
import com.ghostpanter.jsottplayer.util.SafeArea
import com.ghostpanter.jsottplayer.util.Urls
import com.ghostpanter.jsottplayer.data.Channel
import com.ghostpanter.jsottplayer.data.DecoderMode
import com.ghostpanter.jsottplayer.data.NowNext
import com.ghostpanter.jsottplayer.data.Programme
import com.ghostpanter.jsottplayer.player.ChannelPreloader
import com.ghostpanter.jsottplayer.player.PlayerEngine
import com.ghostpanter.jsottplayer.player.StreamUrlCache
import com.ghostpanter.jsottplayer.player.Timeshift
import com.ghostpanter.jsottplayer.player.TimeshiftRange
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.PlaybackException
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.ui.PlayerView
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class PlayerActivity : AppCompatActivity() {
    private val handler = Handler(Looper.getMainLooper())
    private lateinit var playerView: PlayerView
    private lateinit var zapCard: View
    private lateinit var zapLogo: ImageView
    private lateinit var zapName: TextView
    private lateinit var zapNow: TextView
    private lateinit var zapProgress: ProgressBar
    private lateinit var zapDebugHud: TextView
    private var confirmDownHandled = false
    private var zapPressElapsed = 0L
    private var zapOutcome = ""
    private var zapUrlCache = ""
    private lateinit var overlay: View
    private lateinit var overlayChannel: TextView
    private lateinit var overlayClock: TextView
    private lateinit var clockBinder: ClockBinder
    private lateinit var overlayNow: TextView
    private lateinit var overlayNext: TextView
    private lateinit var programmeProgress: ProgressBar
    private lateinit var btnChannelList: ImageButton
    private lateinit var guideOverlay: View
    private lateinit var guideList: RecyclerView
    private lateinit var timeshiftOverlay: View
    private lateinit var timeshiftProgramme: TextView
    private lateinit var btnTimeshiftPlay: ImageButton
    private lateinit var btnTimeshiftRewind: ImageButton
    private lateinit var btnTimeshiftForward: ImageButton
    private lateinit var timeshiftPosition: TextView
    private lateinit var timeshiftSeek: SeekBar
    private lateinit var timeshiftLiveBadge: TextView
    private lateinit var epgOverlay: EpgGridView
    private lateinit var messageBox: LinearLayout
    private lateinit var messageView: TextView
    private lateinit var bufferingView: ProgressBar
    private lateinit var guideAdapter: ChannelAdapter
    private lateinit var menuGroupList: RecyclerView
    private lateinit var menuGroupAdapter: GroupAdapter
    private var menuAll: List<Channel> = emptyList()
    private lateinit var menuGroupDivider: View
    private lateinit var menuGroupHint: TextView
    private lateinit var progLogo: ImageView
    private lateinit var progChannel: TextView
    private lateinit var progNowTitle: TextView
    private lateinit var progNowTime: TextView
    private lateinit var progProgress: ProgressBar
    private lateinit var progDesc: TextView
    private lateinit var progUpcoming: TextView
    private var menuFocusedGroup = ""
    private var menuSelectedGroup = GroupAdapter.GROUP_ALL

    private var player: ExoPlayer? = null
    private var playlistId: String = ""
    private var keys: ArrayList<String> = arrayListOf()
    private var index: Int = 0
    private var hideRunnable: Runnable? = null
    private var clockRunnable: Runnable? = null
    private var timeshiftTicker: Runnable? = null
    private var retriedSoft = false
    private var previewChannelKey: String = ""
    private var openingChannel = false
    private var preloader: ChannelPreloader? = null
    private var rememberedKey = ""
    private var chromePadApplied = false
    private var errorVisible = false
    private var bufferHintRunnable: Runnable? = null
    private var seekingByUser = false
    private var epgLoadGen = 0
    private var epgLastFrom = 0L
    private var epgLastTo = 0L
    private var pauseRealtime = 0L
    private var pauseLiveEdgeMs = 0L
    private val clockFormat = SimpleDateFormat("HH:mm", Locale.getDefault())
    private val timeFormat = SimpleDateFormat("M月d日 HH:mm", Locale.CHINA)
    private val timeOfDayFormat = SimpleDateFormat("HH:mm:ss", Locale.getDefault())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        setContentView(R.layout.activity_player)
        playerView = findViewById(R.id.playerView)
        zapCard = findViewById(R.id.zapCard)
        zapLogo = findViewById(R.id.zapLogo)
        zapName = findViewById(R.id.zapName)
        zapNow = findViewById(R.id.zapNow)
        zapProgress = findViewById(R.id.zapProgress)
        zapDebugHud = findViewById(R.id.zapDebugHud)
        if (BuildConfig.DEBUG) {
            zapDebugHud.visibility = View.VISIBLE
            zapDebugHud.text = "zap: —"
        }
        overlay = findViewById(R.id.overlay)
        overlayChannel = findViewById(R.id.overlayChannel)
        overlayClock = findViewById(R.id.clockTime)
        clockBinder = ClockBinder(overlayClock, findViewById(R.id.clockDate))
        clockBinder.start()
        overlayNow = findViewById(R.id.overlayNow)
        overlayNext = findViewById(R.id.overlayNext)
        programmeProgress = findViewById(R.id.programmeProgress)
        btnChannelList = findViewById(R.id.btnChannelList)
        guideOverlay = findViewById(R.id.guideOverlay)
        guideList = findViewById(R.id.guideList)
        menuGroupList = findViewById(R.id.menuGroupList)
        menuGroupDivider = findViewById(R.id.menuGroupDivider)
        menuGroupHint = findViewById(R.id.menuGroupHint)
        progLogo = findViewById(R.id.progLogo)
        progChannel = findViewById(R.id.progChannel)
        progNowTitle = findViewById(R.id.progNowTitle)
        progNowTime = findViewById(R.id.progNowTime)
        progProgress = findViewById(R.id.progProgress)
        progDesc = findViewById(R.id.progDesc)
        progUpcoming = findViewById(R.id.progUpcoming)
        timeshiftOverlay = findViewById(R.id.timeshiftOverlay)
        timeshiftProgramme = findViewById(R.id.timeshiftProgramme)
        btnTimeshiftPlay = findViewById(R.id.btnTimeshiftPlay)
        btnTimeshiftRewind = findViewById(R.id.btnTimeshiftRewind)
        btnTimeshiftForward = findViewById(R.id.btnTimeshiftForward)
        timeshiftPosition = findViewById(R.id.timeshiftPosition)
        timeshiftSeek = findViewById(R.id.timeshiftSeek)
        timeshiftLiveBadge = findViewById(R.id.timeshiftLiveBadge)
        epgOverlay = findViewById(R.id.epgOverlay)
        messageBox = findViewById(R.id.messageBox)
        messageView = findViewById(R.id.messageView)
        bufferingView = findViewById(R.id.bufferingView)

        playerView.useController = false
        playerView.setControllerAutoShow(false)
        playerView.hideController()
        playerView.isClickable = false
        playerView.isFocusable = false
        playerView.isFocusableInTouchMode = false
        applyPlayerChromePadding()
        preloader = ChannelPreloader(applicationContext)
        // Touch on the video surface opens the same channel menu as OK (tablet = confirm).
        val touchRoot = findViewById<View>(R.id.contentFrame)
        touchRoot.isClickable = true
        touchRoot.isFocusable = false
        touchRoot.setOnClickListener {
            when {
                isEpgVisible() -> hideEpgGuide()
                isGuideVisible() -> hideGuide()
                isTimeshiftVisible() -> hideTimeshiftBar()
                else -> toggleGuide()
            }
        }
        touchRoot.setOnLongClickListener {
            when {
                isEpgVisible() -> { hideEpgGuide(); true }
                isGuideVisible() -> { hideGuide(); true }
                isTimeshiftVisible() -> { hideTimeshiftBar(); true }
                else -> { toggleGuide(); true }
            }
        }
        btnChannelList.isFocusable = false
        btnChannelList.isFocusableInTouchMode = false
        btnChannelList.setOnClickListener { toggleGuide() }
        btnTimeshiftPlay.setOnClickListener { toggleTimeshiftPause() }
        btnTimeshiftRewind.setOnClickListener { seekBy(-PlayerEngine.SEEK_STEP_MS.toLong()) }
        btnTimeshiftForward.setOnClickListener { seekBy(PlayerEngine.SEEK_STEP_MS.toLong()) }
        timeshiftLiveBadge.setOnClickListener { jumpToLive(resume = true, notify = false) }
        timeshiftSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                currentRange()?.let { timeshiftPosition.text = formatPosition(it, it.positionOf(progress)) }
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) {
                seekingByUser = true
            }
            override fun onStopTrackingTouch(seekBar: SeekBar) {
                seekingByUser = false
                currentRange()?.let { seekTo(it.positionOf(seekBar.progress)) }
            }
        })

        val catalog = PlayerApp.instance.catalog
        guideAdapter = ChannelAdapter(
            logoLookup = { url -> catalog.logoFile(url) },
            isFavorite = { key -> catalog.prefs.isFavorite(catalog.favKey(playlistId, key)) },
            onPlay = { menuPick(it) },
            onFavorite = { toggleFavorite(it) },
            onFocused = { previewChannelKey = it.key },
            translucent = true
        )
        guideList.layoutManager = LinearLayoutManager(this)
        guideList.adapter = guideAdapter
        menuGroupAdapter = GroupAdapter(
            onClick = { selectMenuGroup(it.id) },
            onFocused = { menuFocusedGroup = it.id },
            translucent = true
        )
        menuGroupList.layoutManager = LinearLayoutManager(this)
        menuGroupList.adapter = menuGroupAdapter

        playlistId = intent.getStringExtra(EXTRA_PLAYLIST) ?: ""
        keys = intent.getStringArrayListExtra(EXTRA_KEYS) ?: arrayListOf()
        val startKey = intent.getStringExtra(EXTRA_CHANNEL) ?: ""
        index = keys.indexOf(startKey).let { if (it >= 0) it else 0 }
        attachPlayer(catalog.prefs.decoderMode())
        playCurrent()
        if (intent.getBooleanExtra(EXTRA_SHOW_EPG, false)) {
            playerView.post { if (!isFinishing) showEpgGuide() }
        }
    }

    override fun onStop() {
        super.onStop()
        if (isFinishing) releasePlayer()
    }

    override fun onDestroy() {
        super.onDestroy()
        hideRunnable?.let { handler.removeCallbacks(it) }
        clockRunnable?.let { handler.removeCallbacks(it) }
        clockBinder.stop()
        stopTimeshiftTicker()
        cancelBufferHint()
        preloader?.release()
        preloader = null
        releasePlayer()
    }

    @Deprecated("Deprecated in Java")
    override fun onBackPressed() {
        when {
            isEpgVisible() -> hideEpgGuide()
            isTimeshiftVisible() -> hideTimeshiftBar()
            isGuideVisible() && menuGroupsExpanded() -> collapseMenuGroups(focusChannels = true)
            isGuideVisible() -> hideGuide()
            overlay.visibility == View.VISIBLE -> hideOverlay()
            else -> super.onBackPressed()
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (BuildConfig.DEBUG && event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            Log.d(TAG, "key down code=${event.keyCode} scan=${event.scanCode} src=${event.source}")
        }
        // Confirm must be handled here so PlayerView / info-bar / focused children
        // cannot swallow DPAD_CENTER before Activity.onKeyDown (t108).
        if (isEpgVisible()) {
            // EpgGridView owns OK / arrows while the guide is open.
            if (isPlayPauseKey(event.keyCode)) return true
            return super.dispatchKeyEvent(event)
        }
        if (isConfirmKey(event.keyCode)) {
            when (event.action) {
                KeyEvent.ACTION_DOWN -> {
                    if (event.repeatCount == 0 && !confirmDownHandled) {
                        confirmDownHandled = true
                        handleConfirmKey()
                    }
                    return true
                }
                KeyEvent.ACTION_UP -> {
                    confirmDownHandled = false
                    return true
                }
            }
            return true
        }
        if (isPlayPauseKey(event.keyCode)) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                toggleTimeshiftPause()
            }
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun isConfirmKey(keyCode: Int): Boolean {
        return keyCode == KeyEvent.KEYCODE_DPAD_CENTER ||
            keyCode == KeyEvent.KEYCODE_ENTER ||
            keyCode == KeyEvent.KEYCODE_NUMPAD_ENTER ||
            keyCode == KeyEvent.KEYCODE_BUTTON_A ||
            keyCode == KeyEvent.KEYCODE_BUTTON_SELECT ||
            keyCode == KeyEvent.KEYCODE_SPACE
    }

    private fun handleConfirmKey() {
        when {
            isGuideVisible() -> {
                if (menuGroupsExpanded() && menuGroupList.hasFocus()) {
                    val id = menuFocusedGroup.ifBlank { menuSelectedGroup }
                    selectMenuGroup(id)
                } else {
                    focusedOrCurrentChannel()?.let { menuPick(it) }
                }
            }
            isTimeshiftVisible() -> toggleTimeshiftPause()
            else -> toggleGuide()
        }
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        // Confirm keys are fully handled in dispatchKeyEvent.
        if (isConfirmKey(keyCode)) return true
        if (isEpgVisible()) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN,
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT -> return false
                KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_INFO, KeyEvent.KEYCODE_MENU -> {
                    hideEpgGuide()
                    return true
                }
            }
            return super.onKeyDown(keyCode, event)
        }
        if (isTimeshiftVisible() && !isGuideVisible()) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND,
                KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                    seekBy(-PlayerEngine.SEEK_STEP_MS.toLong())
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD,
                KeyEvent.KEYCODE_MEDIA_NEXT -> {
                    seekBy(PlayerEngine.SEEK_STEP_MS.toLong())
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP -> {
                    zap(1)
                    return true
                }
                KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    zap(-1)
                    return true
                }
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_INFO -> {
                    toggleEpgGuide()
                    return true
                }
                KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_BOOKMARK -> {
                    currentChannel()?.let { toggleFavorite(it) }
                    return true
                }
            }
        }
        if (isGuideVisible()) {
            when (keyCode) {
                KeyEvent.KEYCODE_DPAD_LEFT -> {
                    if (!menuGroupsExpanded()) expandMenuGroups()
                    return true
                }
                KeyEvent.KEYCODE_DPAD_RIGHT -> {
                    if (menuGroupsExpanded()) {
                        val id = menuFocusedGroup.ifBlank { menuSelectedGroup }
                        selectMenuGroup(id)
                    }
                    return true
                }
                KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_DPAD_DOWN -> return false
                KeyEvent.KEYCODE_CHANNEL_UP -> {
                    zap(1)
                    return true
                }
                KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                    zap(-1)
                    return true
                }
                KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_INFO -> {
                    toggleEpgGuide()
                    return true
                }
                KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_BOOKMARK -> {
                    focusedOrCurrentChannel()?.let { toggleFavorite(it) }
                    return true
                }
            }
            return super.onKeyDown(keyCode, event)
        }
        when (keyCode) {
            KeyEvent.KEYCODE_DPAD_UP, KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_MEDIA_NEXT -> {
                zap(1)
                return true
            }
            KeyEvent.KEYCODE_DPAD_DOWN, KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_MEDIA_PREVIOUS -> {
                zap(-1)
                return true
            }
            KeyEvent.KEYCODE_MENU, KeyEvent.KEYCODE_GUIDE, KeyEvent.KEYCODE_INFO -> {
                toggleEpgGuide()
                return true
            }
            KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_BOOKMARK -> {
                currentChannel()?.let { toggleFavorite(it) }
                return true
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun isPlayPauseKey(keyCode: Int): Boolean {
        return keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE ||
            keyCode == KeyEvent.KEYCODE_MEDIA_PLAY ||
            keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE ||
            keyCode == KeyEvent.KEYCODE_HEADSETHOOK
    }

    private fun attachPlayer(mode: DecoderMode) {
        releasePlayer()
        retriedSoft = mode == DecoderMode.SOFTWARE
        val timeout = PlayerApp.instance.catalog.prefs.playbackTimeoutSec() * 1000
        val p = PlayerEngine.create(this, mode, timeout)
        bindMainListener(p)
        player = p
        playerView.player = p
        playerView.useController = false
        playerView.setControllerAutoShow(false)
        playerView.hideController()
        preloader?.configure(mode, timeout)
    }

    private fun bindMainListener(p: ExoPlayer) {
        p.addListener(object : Player.Listener {
            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_BUFFERING -> onBufferingState()
                    Player.STATE_READY, Player.STATE_ENDED -> {
                        openingChannel = false
                        cancelBufferHint()
                        hideTransientMessage()
                        if (isTimeshiftVisible()) bindTimeshiftBar()
                        if (playbackState == Player.STATE_READY) {
                            rememberCurrent()
                            schedulePreload()
                        }
                    }
                }
            }

            override fun onRenderedFirstFrame() {
                onZapFirstFrame()
            }

            override fun onPlayerError(error: PlaybackException) {
                openingChannel = false
                cancelBufferHint()
                val kind = PlayerEngine.describeError(error)
                if (kind == "DECODER" && !retriedSoft) {
                    retriedSoft = true
                    showMessage(getString(R.string.switch_decoder), spinner = true, isError = false)
                    attachPlayer(DecoderMode.SOFTWARE)
                    playCurrent(keepGuide = isGuideVisible())
                    return
                }
                showMessage(errorText(kind), spinner = false, isError = true)
            }

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) {
                    // Audio-only channels never render a video frame: drop the card shortly after audio starts.
                    handler.postDelayed({ if (!isFinishing) hideZapCard() }, 2500L)
                    openingChannel = false
                    cancelBufferHint()
                    hideTransientMessage()
                    rememberCurrent()
                    schedulePreload()
                }
                if (isTimeshiftVisible()) bindTimeshiftBar()
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                updateTimeshiftPlayIcon(playWhenReady)
            }
        })
    }

    private fun playCurrent(keepGuide: Boolean = false) {
        val ch = currentChannel() ?: return
        rememberedKey = ""
        hideTimeshiftBar()
        if (keepGuide || isGuideVisible()) {
            guideAdapter.playingKey = ch.key
            bindPreview(ch)
            scrollGuideTo(ch.key, requestFocus = false)
        } else {
            showOverlay()
        }
        bindInfo(ch)
        showZapCard(ch)
        openingChannel = true
        cancelBufferHint()
        preloader?.cancelPending()
        showMessage(getString(R.string.player_loading), spinner = true, isError = false)
        pauseRealtime = 0L
        pauseLiveEdgeMs = 0L
        if (zapPressElapsed == 0L) zapPressElapsed = SystemClock.elapsedRealtime()
        val warmed = preloader?.takeReady(ch.key)
        zapOutcome = preloader?.lastReason ?: "n/a"
        if (warmed != null) zapUrlCache = "preloaded"
        if (warmed != null) {
            adoptPreloaded(warmed)
            return
        }
        val p = player ?: return
        // Item 2: use the pre-resolved final URL when we have one (60s TTL), else the original.
        val resolved = StreamUrlCache.peek(ch.playUrl)
        zapUrlCache = if (resolved != ch.playUrl) "url-cache:hit" else "url-cache:miss"
        p.setMediaItem(PlayerEngine.mediaItem(resolved))
        p.prepare()
        p.playWhenReady = true
        updateZapHud("zap ${zapOutcome} ${zapUrlCache} …")
        warmNeighbours()
    }

    /** Item 2: resolve + warm ±3 neighbours' URLs off the main thread. */
    private fun warmNeighbours() {
        val urls = ArrayList<String>()
        for (d in intArrayOf(1, -1, 2, -2, 3, -3)) channelAt(index + d)?.let { urls.add(it.playUrl) }
        StreamUrlCache.warmAsync(urls)
    }

    /** Item 5: logo + name + now programme over black until the first frame renders. */
    private fun showZapCard(ch: Channel) {
        val catalog = PlayerApp.instance.catalog
        zapName.text = ch.name
        Glide.with(zapLogo.context)
            .load(catalog.logoFile(ch.logoUrl) ?: ch.logoUrl.ifBlank { null })
            .placeholder(R.drawable.ic_logo_placeholder)
            .error(R.drawable.ic_logo_placeholder)
            .into(zapLogo)
        val nn = catalog.nowNext(playlistId, ch)
        zapNow.text = if (nn.now != null) getString(R.string.now_prefix, nn.now.title) else getString(R.string.no_programme)
        bindProgress(zapProgress, nn)
        zapCard.visibility = View.VISIBLE
    }

    private fun hideZapCard() {
        zapCard.visibility = View.GONE
    }

    private fun zap(delta: Int) {
        if (keys.isEmpty()) return
        zapPressElapsed = SystemClock.elapsedRealtime()
        index = (index + delta + keys.size) % keys.size
        retriedSoft = PlayerApp.instance.catalog.prefs.decoderMode() == DecoderMode.SOFTWARE
        playCurrent(keepGuide = isGuideVisible())
    }

    private fun switchToChannel(channel: Channel) {
        if (keys.isEmpty() || keys.none { it == channel.key }) {
            val all = PlayerApp.instance.catalog.loadChannels(playlistId)
            if (all.isNotEmpty()) {
                keys = ArrayList(all.map { it.key })
            }
        }
        val pos = keys.indexOf(channel.key)
        if (pos < 0) return
        if (pos == index && player?.playWhenReady == true) {
            bindPreview(channel)
            return
        }
        index = pos
        retriedSoft = PlayerApp.instance.catalog.prefs.decoderMode() == DecoderMode.SOFTWARE
        playCurrent(keepGuide = true)
    }

    private fun currentChannel(): Channel? {
        if (keys.isEmpty() || index !in keys.indices) return null
        return PlayerApp.instance.catalog.channelByKey(playlistId, keys[index])
    }

    private fun focusedOrCurrentChannel(): Channel? {
        return guideAdapter.items().firstOrNull { it.key == previewChannelKey } ?: currentChannel()
    }

    private fun toggleFavorite(channel: Channel) {
        val catalog = PlayerApp.instance.catalog
        val added = catalog.prefs.toggleFavorite(catalog.favKey(playlistId, channel.key))
        Toast.makeText(
            this,
            if (added) R.string.added_favorite else R.string.removed_favorite,
            Toast.LENGTH_SHORT
        ).show()
        if (isGuideVisible()) {
            val pos = guideAdapter.indexOfKey(channel.key)
            if (pos >= 0) guideAdapter.notifyItemChanged(pos)
        } else if (!isTimeshiftVisible()) {
            showOverlay()
        }
    }

    private fun bindInfo(ch: Channel) {
        overlayChannel.text = ch.name
        clockBinder.refresh()
        val nn = PlayerApp.instance.catalog.nowNext(playlistId, ch)
        overlayNow.text = if (nn.now != null) getString(R.string.now_prefix, nn.now.title) else getString(R.string.no_programme)
        overlayNext.text = if (nn.next != null) getString(R.string.next_prefix, nn.next.title) else getString(R.string.next_none)
        bindProgress(programmeProgress, nn)
        startClock()
    }

    /** Fill the programme column for the highlighted channel (no zapping happens here). */
    private fun bindPreview(channel: Channel) {
        previewChannelKey = channel.key
        progChannel.text = channel.name
        val catalog = PlayerApp.instance.catalog
        Glide.with(progLogo.context)
            .load(catalog.logoFile(channel.logoUrl) ?: channel.logoUrl.ifBlank { null })
            .placeholder(R.drawable.ic_logo_placeholder)
            .error(R.drawable.ic_logo_placeholder)
            .into(progLogo)
        val nn = catalog.nowNext(playlistId, channel)
        val now = nn.now
        if (now != null) {
            progNowTitle.text = now.title.ifBlank { getString(R.string.no_programme) }
            progNowTime.text = getString(
                R.string.programme_time,
                timeFormat.format(Date(now.startMs)),
                timeFormat.format(Date(now.stopMs))
            )
            progDesc.text = now.description.ifBlank { getString(R.string.programme_no_desc) }
        } else {
            progNowTitle.text = getString(R.string.no_programme)
            progNowTime.text = ""
            progDesc.text = getString(R.string.programme_no_desc)
        }
        val upcoming = catalog.upcoming(playlistId, channel, limit = 5)
        if (upcoming.isEmpty()) {
            progUpcoming.text = getString(R.string.upcoming_header) + "\n" + getString(R.string.next_none)
        } else {
            val body = StringBuilder(getString(R.string.upcoming_header))
            upcoming.forEach { p ->
                body.append('\n').append(
                    getString(R.string.upcoming_line, timeFormat.format(Date(p.startMs)), p.title)
                )
            }
            progUpcoming.text = body.toString()
        }
        bindProgress(progProgress, nn)
    }

    private fun bindProgress(bar: ProgressBar, nn: NowNext) {
        val now = nn.now
        if (now != null && now.stopMs > now.startMs) {
            val span = now.stopMs - now.startMs
            val pos = (System.currentTimeMillis() - now.startMs).coerceIn(0L, span)
            bar.visibility = View.VISIBLE
            bar.progress = ((pos * 1000L) / span).toInt()
        } else {
            bar.visibility = View.GONE
        }
    }

    private fun toggleOverlay() {
        if (isGuideVisible()) {
            hideGuide()
            return
        }
        if (overlay.visibility == View.VISIBLE) hideOverlay() else showOverlay()
    }

    private fun showOverlay() {
        if (isGuideVisible() || isTimeshiftVisible()) return
        overlay.visibility = View.VISIBLE
        currentChannel()?.let { bindInfo(it) }
        scheduleHide()
    }

    private fun hideOverlay() {
        overlay.visibility = View.GONE
        hideRunnable?.let { handler.removeCallbacks(it) }
    }

    private fun isGuideVisible(): Boolean = guideOverlay.visibility == View.VISIBLE

    private fun toggleGuide() {
        if (isGuideVisible()) hideGuide() else showGuide()
    }

    private fun showGuide() {
        hideOverlay()
        hideTimeshiftBar()
        hideEpgGuide()
        hideRunnable?.let { handler.removeCallbacks(it) }
        val catalog = PlayerApp.instance.catalog
        var all = catalog.loadChannels(playlistId)
        if (all.isEmpty()) all = keys.mapNotNull { catalog.channelByKey(playlistId, it) }
        menuAll = all
        val playing = currentChannel()
        guideAdapter.playingKey = playing?.key.orEmpty()
        // Start in the playing channel's group (or 全部 when that group is gone).
        val playingGroup = playing?.group?.ifBlank { "其他" }
        menuSelectedGroup = if (playingGroup != null && all.any { it.group.ifBlank { "其他" } == playingGroup }) {
            playingGroup
        } else {
            GroupAdapter.GROUP_ALL
        }
        bindMenuGroups()
        menuGroupList.visibility = View.GONE
        menuGroupDivider.visibility = View.GONE
        updateMenuHint()
        // Uniform black backing behind the whole menu body (Settings 「菜单背景深浅」, default 5%).
        val backingAlpha = (catalog.prefs.menuBackingPercent() * 255 + 50) / 100
        guideOverlay.setBackgroundColor(backingAlpha shl 24)
        guideOverlay.visibility = View.VISIBLE
        bindMenuChannels(focusKey = playing?.key.orEmpty())
        playing?.let { bindPreview(it) }
    }

    private fun bindMenuGroups() {
        val catalog = PlayerApp.instance.catalog
        val all = menuAll
        val favCount = all.count { catalog.prefs.isFavorite(catalog.favKey(playlistId, it.key)) }
        val historyKeys = catalog.prefs.history()
            .filter { it.startsWith("$playlistId::") }
            .map { it.substring(playlistId.length + 2) }
            .toSet()
        val recentCount = all.count { historyKeys.contains(it.key) }
        val items = mutableListOf(
            GroupItem(GroupAdapter.GROUP_ALL, getString(R.string.group_all), all.size),
            GroupItem(GroupAdapter.GROUP_FAV, getString(R.string.group_favorites), favCount),
            GroupItem(GroupAdapter.GROUP_RECENT, getString(R.string.group_recent), recentCount)
        )
        catalog.groups(all).forEach { g ->
            items.add(GroupItem(g, g, all.count { it.group.ifBlank { "其他" } == g }))
        }
        if (items.none { it.id == menuSelectedGroup }) menuSelectedGroup = GroupAdapter.GROUP_ALL
        menuGroupAdapter.selectedId = menuSelectedGroup
        menuGroupAdapter.submit(items)
    }

    private fun menuVisibleChannels(): List<Channel> {
        val catalog = PlayerApp.instance.catalog
        val all = menuAll
        return when (menuSelectedGroup) {
            GroupAdapter.GROUP_ALL -> all
            GroupAdapter.GROUP_FAV -> all.filter { catalog.prefs.isFavorite(catalog.favKey(playlistId, it.key)) }
            GroupAdapter.GROUP_RECENT -> {
                val history = catalog.prefs.history()
                    .filter { it.startsWith("$playlistId::") }
                    .map { it.substring(playlistId.length + 2) }
                val byKey = all.associateBy { it.key }
                history.mapNotNull { byKey[it] }.distinctBy { it.key }
            }
            else -> all.filter { it.group.ifBlank { "其他" } == menuSelectedGroup }
        }
    }

    private fun selectMenuGroup(id: String) {
        menuSelectedGroup = id
        menuGroupAdapter.selectedId = id
        collapseMenuGroups(focusChannels = false)
        updateMenuHint()
        bindMenuChannels(focusKey = currentChannel()?.key.orEmpty(), requestFocus = true)
    }

    private fun menuGroupsExpanded(): Boolean = menuGroupList.visibility == View.VISIBLE

    private fun expandMenuGroups() {
        menuGroupList.visibility = View.VISIBLE
        menuGroupDivider.visibility = View.VISIBLE
        menuFocusedGroup = menuSelectedGroup
        menuGroupList.post {
            val pos = menuGroupAdapter.items().indexOfFirst { it.id == menuSelectedGroup }.coerceAtLeast(0)
            (menuGroupList.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(pos, menuGroupList.height / 3)
            menuGroupList.post { menuGroupList.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus() }
        }
    }

    private fun collapseMenuGroups(focusChannels: Boolean) {
        if (!menuGroupsExpanded()) return
        menuGroupList.visibility = View.GONE
        menuGroupDivider.visibility = View.GONE
        if (focusChannels) {
            guideList.post {
                val keyNow = previewChannelKey.ifBlank { currentChannel()?.key.orEmpty() }
                val pos = guideAdapter.indexOfKey(keyNow).let { if (it >= 0) it else 0 }
                guideList.findViewHolderForAdapterPosition(pos)?.itemView?.requestFocus()
            }
        }
    }

    private fun updateMenuHint() {
        val title = menuGroupAdapter.items().firstOrNull { it.id == menuSelectedGroup }?.title
            ?: getString(R.string.group_all)
        menuGroupHint.text = getString(R.string.menu_groups_hint, Urls.maskText(title))
    }

    private fun bindMenuChannels(focusKey: String, requestFocus: Boolean = true) {
        val catalog = PlayerApp.instance.catalog
        val list = menuVisibleChannels()
        guideAdapter.submit(list, emptyMap())
        if (list.isNotEmpty()) {
            Thread {
                val info = catalog.nowNextBatch(playlistId, list)
                handler.post {
                    if (isFinishing || !isGuideVisible()) return@post
                    if (guideAdapter.items() == list) guideAdapter.updateNowNext(info)
                }
            }.also { it.isDaemon = true }.start()
        }
        guideList.post {
            val pos = guideAdapter.indexOfKey(focusKey)
            if (pos >= 0) {
                scrollGuideTo(focusKey, requestFocus = requestFocus)
            } else {
                (guideList.layoutManager as? LinearLayoutManager)?.scrollToPositionWithOffset(0, 0)
                if (requestFocus) {
                    guideList.post { guideList.findViewHolderForAdapterPosition(0)?.itemView?.requestFocus() }
                }
            }
        }
    }

    /** OK on a channel in the menu: zap list becomes the visible group, play, then close. */
    private fun menuPick(channel: Channel) {
        val list = guideAdapter.items()
        val curKey = currentChannel()?.key
        if (list.isNotEmpty() && list.any { it.key == channel.key }) {
            keys = ArrayList(list.map { it.key })
            index = keys.indexOf(curKey ?: "").let { if (it >= 0) it else keys.indexOf(channel.key) }
        }
        hideGuide()
        zapPressElapsed = SystemClock.elapsedRealtime()
        if (channel.key == curKey && player?.playWhenReady == true) {
            schedulePreload()
            return
        }
        val pos = keys.indexOf(channel.key)
        if (pos < 0) return
        index = pos
        retriedSoft = PlayerApp.instance.catalog.prefs.decoderMode() == DecoderMode.SOFTWARE
        playCurrent(keepGuide = false)
    }

    private fun hideGuide() {
        menuGroupList.visibility = View.GONE
        menuGroupDivider.visibility = View.GONE
        guideOverlay.visibility = View.GONE
        previewChannelKey = ""
    }

    private fun scrollGuideTo(key: String, requestFocus: Boolean) {
        val pos = guideAdapter.indexOfKey(key)
        if (pos < 0) return
        val lm = guideList.layoutManager as? LinearLayoutManager
        lm?.scrollToPositionWithOffset(pos, guideList.height / 3)
        if (requestFocus) {
            guideList.post {
                val holder = guideList.findViewHolderForAdapterPosition(pos)
                holder?.itemView?.requestFocus()
            }
        }
    }

    private fun isEpgVisible(): Boolean = epgOverlay.visibility == View.VISIBLE

    private fun toggleEpgGuide() {
        if (isEpgVisible()) hideEpgGuide() else showEpgGuide()
    }

    private fun showEpgGuide() {
        hideOverlay()
        hideGuide()
        hideTimeshiftBar()
        hideRunnable?.let { handler.removeCallbacks(it) }
        val catalog = PlayerApp.instance.catalog
        var list = keys.mapNotNull { catalog.channelByKey(playlistId, it) }
        if (list.isEmpty()) {
            list = catalog.loadChannels(playlistId)
            if (list.isNotEmpty()) keys = ArrayList(list.map { it.key })
        }
        val days = catalog.prefs.epgDays()
        val cal = Calendar.getInstance()
        cal.set(Calendar.MINUTE, 0)
        cal.set(Calendar.SECOND, 0)
        cal.set(Calendar.MILLISECOND, 0)
        val start = cal.timeInMillis - 2L * 60L * 60L * 1000L
        val end = System.currentTimeMillis() + days * 24L * 60L * 60L * 1000L
        epgLastFrom = 0L
        epgLastTo = 0L
        epgOverlay.backingPercent = catalog.prefs.menuBackingPercent()
        epgOverlay.overlayMode = true
        epgOverlay.headerLeftInset = 0
        epgOverlay.guideTitle = getString(R.string.action_epg)
        epgOverlay.listener = object : EpgGridView.Listener {
            override fun onWindowNeeded(fromMs: Long, toMs: Long) {
                loadEpgWindow(list, fromMs, toMs)
            }

            override fun onPlayRequested(channel: Channel, programme: Programme?) {
                // Confirm only switches the channel; keep the translucent guide open (t101).
                switchToChannel(channel)
            }

            override fun isFavorite(channel: Channel): Boolean {
                return catalog.prefs.isFavorite(catalog.favKey(playlistId, channel.key))
            }

            override fun logoFile(channel: Channel) = catalog.logoFile(channel.logoUrl)
        }
        epgOverlay.visibility = View.VISIBLE
        epgOverlay.setData(list, start, end, currentChannel()?.key)
        epgOverlay.requestFocus()
    }

    private fun hideEpgGuide() {
        if (!isEpgVisible()) return
        epgOverlay.visibility = View.GONE
        epgLoadGen++
    }

    private fun loadEpgWindow(channels: List<Channel>, fromMs: Long, toMs: Long) {
        if (kotlin.math.abs(fromMs - epgLastFrom) < 20L * 60L * 1000L &&
            kotlin.math.abs(toMs - epgLastTo) < 20L * 60L * 1000L
        ) {
            return
        }
        epgLastFrom = fromMs
        epgLastTo = toMs
        val gen = ++epgLoadGen
        val pid = playlistId
        Thread {
            val map = PlayerApp.instance.catalog.programmesWindow(pid, channels, fromMs, toMs)
            handler.post {
                if (isFinishing || gen != epgLoadGen || !isEpgVisible()) return@post
                epgOverlay.setProgrammes(map)
            }
        }.also { it.isDaemon = true }.start()
    }

    private fun isTimeshiftVisible(): Boolean = timeshiftOverlay.visibility == View.VISIBLE

    private fun toggleTimeshiftPause() {
        val p = player ?: return
        if (p.playWhenReady) {
            captureLiveEdge(p)
            p.playWhenReady = false
            hideOverlay()
            hideGuide()
            hideEpgGuide()
            showTimeshiftBar()
        } else if (!isTimeshiftVisible()) {
            showTimeshiftBar()
        } else {
            p.playWhenReady = true
            bindTimeshiftBar()
            if (currentRange()?.atLiveEdge == true) {
                scheduleHideTimeshift()
            }
        }
    }

    private fun showTimeshiftBar() {
        hideOverlay()
        timeshiftOverlay.visibility = View.VISIBLE
        bindTimeshiftBar()
        startTimeshiftTicker()
        btnTimeshiftPlay.post { btnTimeshiftPlay.requestFocus() }
    }

    private fun hideTimeshiftBar() {
        timeshiftOverlay.visibility = View.GONE
        stopTimeshiftTicker()
        seekingByUser = false
    }

    private fun startTimeshiftTicker() {
        stopTimeshiftTicker()
        val r = object : Runnable {
            override fun run() {
                if (isFinishing || !isTimeshiftVisible()) return
                if (!seekingByUser) {
                    if (recoverIfBufferGone()) return
                    bindTimeshiftBar()
                }
                handler.postDelayed(this, 400)
            }
        }
        timeshiftTicker = r
        handler.postDelayed(r, 400)
    }

    private fun stopTimeshiftTicker() {
        timeshiftTicker?.let { handler.removeCallbacks(it) }
        timeshiftTicker = null
    }

    private fun scheduleHideTimeshift() {
        stopTimeshiftTicker()
        val r = Runnable {
            if (player?.playWhenReady == true) hideTimeshiftBar()
        }
        timeshiftTicker = r
        handler.postDelayed(r, 3500)
    }

    private fun captureLiveEdge(p: ExoPlayer) {
        val range = Timeshift.range(p)
        pauseLiveEdgeMs = range?.liveEdgeMs ?: p.currentPosition
        pauseRealtime = SystemClock.elapsedRealtime()
    }

    private fun estimatedLiveEdge(): Long? {
        if (pauseRealtime <= 0L) return null
        return pauseLiveEdgeMs + (SystemClock.elapsedRealtime() - pauseRealtime)
    }

    private fun currentRange(): TimeshiftRange? {
        val p = player ?: return null
        val estimated = if (p.playWhenReady) null else estimatedLiveEdge()
        return Timeshift.range(p, estimated)
    }

    private fun bindTimeshiftBar() {
        val p = player ?: return
        val range = currentRange() ?: return
        val ch = currentChannel()
        val nn = ch?.let { PlayerApp.instance.catalog.nowNext(playlistId, it) }
        val title = nn?.now?.title
        timeshiftProgramme.text = when {
            ch != null && !title.isNullOrBlank() -> ch.name + "  ·  " + title
            ch != null -> ch.name + "  ·  " + getString(R.string.no_programme)
            else -> getString(R.string.no_programme)
        }
        if (!seekingByUser) {
            timeshiftSeek.progress = range.progressOf(range.positionMs)
        }
        timeshiftSeek.isEnabled = range.seekable
        timeshiftPosition.text = formatPosition(range, range.positionMs)
        timeshiftLiveBadge.isSelected = range.atLiveEdge
        timeshiftLiveBadge.setTextColor(
            if (range.atLiveEdge) resources.getColor(R.color.bg_app) else resources.getColor(R.color.text_primary)
        )
        updateTimeshiftPlayIcon(p.playWhenReady)
    }

    private fun updateTimeshiftPlayIcon(playing: Boolean) {
        if (!::btnTimeshiftPlay.isInitialized) return
        btnTimeshiftPlay.setImageResource(if (playing) R.drawable.ic_pause else R.drawable.ic_play)
        // Center overlay play/pause control removed (t100); timeshift bar keeps its own button.
    }

    private fun formatPosition(range: TimeshiftRange, positionMs: Long): String {
        if (range.wallClockStartMs != C.TIME_UNSET && range.wallClockStartMs > 0L) {
            return timeOfDayFormat.format(Date(range.wallClockStartMs + positionMs))
        }
        val delta = positionMs - range.liveEdgeMs
        val abs = kotlin.math.abs(delta)
        val mm = abs / 60_000L
        val ss = (abs % 60_000L) / 1000L
        return if (delta >= 0L) String.format(Locale.US, "%d:%02d", mm, ss)
        else String.format(Locale.US, "-%d:%02d", mm, ss)
    }

    private fun seekBy(deltaMs: Long) {
        val range = currentRange()
        if (range == null || !range.seekable || range.spanMs < 800L) {
            Toast.makeText(this, R.string.timeshift_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        seekTo(range.positionMs + deltaMs)
    }

    private fun seekTo(positionMs: Long) {
        val p = player ?: return
        val range = currentRange()
        if (range == null || !range.seekable) {
            Toast.makeText(this, R.string.timeshift_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        val target = positionMs.coerceIn(range.startMs, range.liveEdgeMs)
        p.seekTo(target)
        bindTimeshiftBar()
    }

    private fun jumpToLive(resume: Boolean, notify: Boolean) {
        val p = player ?: return
        try {
            p.seekToDefaultPosition()
        } catch (_: Exception) {
            currentRange()?.let { p.seekTo(it.liveEdgeMs) }
        }
        if (resume) p.playWhenReady = true
        pauseRealtime = 0L
        pauseLiveEdgeMs = 0L
        if (notify) {
            Toast.makeText(this, R.string.timeshift_jumped_to_live, Toast.LENGTH_SHORT).show()
        }
        if (isTimeshiftVisible()) bindTimeshiftBar()
        if (resume) scheduleHideTimeshift()
    }

    private fun recoverIfBufferGone(): Boolean {
        val p = player ?: return false
        if (p.playWhenReady) return false
        val range = currentRange() ?: return false
        if (range.liveEdgeMs - range.positionMs > PlayerEngine.BACK_BUFFER_MS + 3_000L) {
            jumpToLive(resume = true, notify = true)
            return true
        }
        return false
    }

    private fun scheduleHide() {
        hideRunnable?.let { handler.removeCallbacks(it) }
        if (isGuideVisible() || isTimeshiftVisible()) return
        val r = Runnable {
            if (!isGuideVisible() && !isTimeshiftVisible()) overlay.visibility = View.GONE
        }
        hideRunnable = r
        handler.postDelayed(r, 4500)
    }

    private fun startClock() {
        clockRunnable?.let { handler.removeCallbacks(it) }
        val r = object : Runnable {
            override fun run() {
                if (isFinishing) return
                clockBinder.refresh()
                currentChannel()?.let { ch ->
                    bindInfo(ch)
                    if (isGuideVisible()) {
                        val preview = guideAdapter.items().firstOrNull { it.key == previewChannelKey } ?: ch
                        bindPreview(preview)
                    }
                }
                handler.postDelayed(this, 30_000)
            }
        }
        clockRunnable = r
        handler.postDelayed(r, 30_000)
    }

    private fun onBufferingState() {
        if (openingChannel) return
        if (errorVisible) return
        scheduleBufferHint()
    }

    private fun scheduleBufferHint() {
        cancelBufferHint()
        val r = Runnable {
            if (isFinishing || openingChannel || errorVisible) return@Runnable
            val current = player ?: return@Runnable
            if (current.playbackState == Player.STATE_BUFFERING) {
                showMessage(getString(R.string.player_buffering), spinner = true, isError = false)
            }
        }
        bufferHintRunnable = r
        handler.postDelayed(r, BUFFER_HINT_DELAY_MS)
    }

    private fun cancelBufferHint() {
        bufferHintRunnable?.let { handler.removeCallbacks(it) }
        bufferHintRunnable = null
    }

    private fun showMessage(text: String, spinner: Boolean, isError: Boolean = false) {
        if (isError) { hideZapCard(); zapPressElapsed = 0L }
        errorVisible = isError
        messageBox.visibility = View.VISIBLE
        messageView.text = text
        bufferingView.visibility = if (spinner) View.VISIBLE else View.GONE
    }

    private fun hideTransientMessage() {
        if (errorVisible) return
        hideMessage()
    }

    private fun hideMessage() {
        errorVisible = false
        messageBox.visibility = View.GONE
    }

    private fun errorText(kind: String): String {
        val detail = when (kind) {
            "TIMEOUT" -> getString(R.string.error_timeout)
            "NETWORK" -> getString(R.string.error_network)
            "TLS" -> getString(R.string.error_tls)
            "DECODER" -> getString(R.string.error_decoder)
            else -> getString(R.string.error_source)
        }
        return getString(R.string.playback_error, detail)
    }

    private fun releasePlayer() {
        playerView.player = null
        player?.release()
        player = null
    }

    private fun adoptPreloaded(warmed: ExoPlayer) {
        val old = player
        playerView.player = null
        bindMainListener(warmed)
        player = warmed
        playerView.player = warmed
        playerView.useController = false
        playerView.hideController()
        warmed.playWhenReady = true
        openingChannel = false
        cancelBufferHint()
        hideTransientMessage()
        try {
            old?.release()
        } catch (_: Exception) {
        }
        rememberCurrent()
        schedulePreload()
        // First-frame callback (bindMainListener) hides the card and logs the zap time.
        handler.postDelayed({ if (!isFinishing) onZapFirstFrame() }, 1500L)
    }

    private fun onZapFirstFrame() {
        hideZapCard()
        if (zapPressElapsed <= 0L) return
        val ms = SystemClock.elapsedRealtime() - zapPressElapsed
        zapPressElapsed = 0L
        Log.d(TAG, "zap first frame ${ms}ms outcome=$zapOutcome $zapUrlCache")
        updateZapHud("zap ${ms}ms · $zapOutcome · $zapUrlCache")
    }

    private fun updateZapHud(text: String) {
        if (!BuildConfig.DEBUG) return
        zapDebugHud.visibility = View.VISIBLE
        zapDebugHud.text = text
    }

    /** Persist the last-played channel once it has actually started (covers zap, EPG OK and warm switches). */
    private fun rememberCurrent() {
        val ch = currentChannel() ?: return
        if (rememberedKey == ch.key) return
        rememberedKey = ch.key
        val catalog = PlayerApp.instance.catalog
        catalog.prefs.setLastChannelKey(playlistId, ch.key)
        catalog.prefs.addHistory(catalog.favKey(playlistId, ch.key))
    }

    private fun schedulePreload() {
        if (openingChannel) return
        val p = player ?: return
        if (!p.playWhenReady) return
        val pl = preloader ?: return
        val prev = channelAt(index - 1)
        val next = channelAt(index + 1)
        pl.schedule(prev, next)
        warmNeighbours()
    }

    private fun channelAt(i: Int): Channel? {
        if (keys.isEmpty()) return null
        val idx = (i % keys.size + keys.size) % keys.size
        return PlayerApp.instance.catalog.channelByKey(playlistId, keys[idx])
    }

    private fun applyPlayerChromePadding() {
        if (chromePadApplied) return
        chromePadApplied = true
        val inset = SafeArea.chromeInsets(this)
        // Video stays edge-to-edge; only chrome overlays are inset for overscan.
        val padded = listOf(overlay, guideOverlay, timeshiftOverlay)
        for (v in padded) {
            v.setPadding(
                v.paddingLeft + inset.left,
                v.paddingTop + inset.top,
                v.paddingRight + inset.right,
                v.paddingBottom + inset.bottom
            )
        }
        val lp = epgOverlay.layoutParams
        if (lp is android.view.ViewGroup.MarginLayoutParams) {
            lp.leftMargin += inset.left
            lp.topMargin += inset.top
            lp.rightMargin += inset.right
            lp.bottomMargin += inset.bottom
            epgOverlay.layoutParams = lp
        }
        epgOverlay.headerLeftInset = 0
    }

    companion object {
        private const val TAG = "PlayerActivity"
        private const val BUFFER_HINT_DELAY_MS = 900L
        private const val EXTRA_PLAYLIST = "playlist"
        private const val EXTRA_CHANNEL = "channel"
        private const val EXTRA_KEYS = "keys"
        private const val EXTRA_SHOW_EPG = "show_epg"

        fun intent(
            context: Context,
            playlistId: String,
            channelKey: String,
            keys: List<String>,
            showEpg: Boolean = false
        ): Intent {
            return Intent(context, PlayerActivity::class.java)
                .putExtra(EXTRA_PLAYLIST, playlistId)
                .putExtra(EXTRA_CHANNEL, channelKey)
                .putStringArrayListExtra(EXTRA_KEYS, ArrayList(keys))
                .putExtra(EXTRA_SHOW_EPG, showEpg)
        }
    }
}
