package com.ghostpanter.jsottplayer.ui

import com.ghostpanter.jsottplayer.util.SafeArea
import com.ghostpanter.jsottplayer.util.Urls
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.widget.Button
import android.widget.EditText
import android.widget.ImageButton
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.ghostpanter.jsottplayer.BuildConfig
import com.ghostpanter.jsottplayer.PlayerApp
import com.ghostpanter.jsottplayer.R
import com.ghostpanter.jsottplayer.data.DecoderMode
import com.ghostpanter.jsottplayer.data.Playlist

class SettingsActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_settings)
        SafeArea.apply(this)
        findViewById<ImageButton>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<TextView>(R.id.aboutView).text =
            getString(R.string.settings_about_body, BuildConfig.VERSION_NAME)

        val prefs = PlayerApp.instance.catalog.prefs
        val timeout = findViewById<EditText>(R.id.timeoutInput)
        timeout.setText(prefs.playbackTimeoutSec().toString())

        when (prefs.decoderMode()) {
            DecoderMode.AUTO -> findViewById<RadioButton>(R.id.decoderAuto).isChecked = true
            DecoderMode.HARDWARE -> findViewById<RadioButton>(R.id.decoderHw).isChecked = true
            DecoderMode.SOFTWARE -> findViewById<RadioButton>(R.id.decoderSw).isChecked = true
        }
        when (prefs.epgDays()) {
            1 -> findViewById<RadioButton>(R.id.days1).isChecked = true
            2 -> findViewById<RadioButton>(R.id.days2).isChecked = true
            3 -> findViewById<RadioButton>(R.id.days3).isChecked = true
            else -> findViewById<RadioButton>(R.id.days7).isChecked = true
        }

        // 菜单背景深浅: persisted immediately; the player reads it each time a menu / guide opens.
        val backingSeek = findViewById<SeekBar>(R.id.menuBackingSeek)
        val backingValue = findViewById<TextView>(R.id.menuBackingValue)
        fun showBacking(step: Int) {
            backingValue.text = getString(R.string.menu_backing_value, step * 5)
        }
        backingSeek.progress = prefs.menuBackingPercent() / 5
        showBacking(backingSeek.progress)
        backingSeek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar, progress: Int, fromUser: Boolean) {
                showBacking(progress)
                prefs.setMenuBackingPercent(progress * 5)
            }
            override fun onStartTrackingTouch(seekBar: SeekBar) {}
            override fun onStopTrackingTouch(seekBar: SeekBar) {}
        })
        findViewById<Button>(R.id.btnBackingMinus).setOnClickListener {
            backingSeek.progress = (backingSeek.progress - 1).coerceAtLeast(0)
        }
        findViewById<Button>(R.id.btnBackingPlus).setOnClickListener {
            backingSeek.progress = (backingSeek.progress + 1).coerceAtMost(backingSeek.max)
        }

        findViewById<Button>(R.id.btnAddPlaylist).setOnClickListener {
            startActivity(Intent(this, SetupActivity::class.java))
        }
        findViewById<Button>(R.id.btnImportLocal).setOnClickListener {
            startActivity(Intent(this, SetupActivity::class.java).putExtra(SetupActivity.EXTRA_PICK, "m3u"))
        }
        findViewById<Button>(R.id.btnSave).setOnClickListener {
            val sec = timeout.text.toString().toIntOrNull() ?: 15
            prefs.setPlaybackTimeoutSec(sec)
            val decoder = when (findViewById<RadioGroup>(R.id.decoderGroup).checkedRadioButtonId) {
                R.id.decoderHw -> DecoderMode.HARDWARE
                R.id.decoderSw -> DecoderMode.SOFTWARE
                else -> DecoderMode.AUTO
            }
            prefs.setDecoderMode(decoder)
            val days = when (findViewById<RadioGroup>(R.id.epgDaysGroup).checkedRadioButtonId) {
                R.id.days1 -> 1
                R.id.days2 -> 2
                R.id.days3 -> 3
                else -> 7
            }
            prefs.setEpgDays(days)
            Toast.makeText(this, R.string.action_save, Toast.LENGTH_SHORT).show()
            finish()
        }
    }

    override fun onResume() {
        super.onResume()
        bindPlaylists()
    }

    private fun bindPlaylists() {
        val catalog = PlayerApp.instance.catalog
        val container = findViewById<LinearLayout>(R.id.playlistContainer)
        container.removeAllViews()
        val inflater = LayoutInflater.from(this)
        val current = catalog.prefs.currentPlaylistId()
        catalog.prefs.playlists().forEach { p ->
            val view = inflater.inflate(R.layout.item_playlist, container, false)
            val name = view.findViewById<TextView>(R.id.nameView)
            val url = view.findViewById<TextView>(R.id.urlView)
            name.text = if (p.id == current) "● " + Urls.maskText(p.name) else Urls.maskText(p.name)
            url.text = displayUrl(p)
            view.findViewById<View>(R.id.selectArea).setOnClickListener {
                catalog.prefs.setCurrentPlaylistId(p.id)
                bindPlaylists()
            }
            view.setOnClickListener {
                catalog.prefs.setCurrentPlaylistId(p.id)
                bindPlaylists()
            }
            view.findViewById<Button>(R.id.btnEdit).setOnClickListener {
                startActivity(Intent(this, SetupActivity::class.java).putExtra(SetupActivity.EXTRA_ID, p.id))
            }
            view.setOnLongClickListener {
                confirmDelete(p)
                true
            }
            container.addView(view)
        }
    }

    private fun confirmDelete(p: Playlist) {
        AlertDialog.Builder(this)
            .setTitle(R.string.action_delete)
            .setMessage(R.string.confirm_delete)
            .setPositiveButton(R.string.action_delete) { _, _ ->
                PlayerApp.instance.catalog.deletePlaylistData(p.id)
                if (PlayerApp.instance.catalog.prefs.playlists().isEmpty()) {
                    startActivity(
                        Intent(this, SetupActivity::class.java).putExtra(SetupActivity.EXTRA_FIRST, true)
                    )
                    finish()
                } else {
                    bindPlaylists()
                }
            }
            .setNegativeButton(R.string.action_cancel, null)
            .show()
    }

    private fun displayUrl(p: Playlist): String {
        if (p.isLocal) {
            val base = getString(R.string.local_file_label, Urls.maskText(p.localM3u))
            return if (p.localEpg.isNotBlank()) base + " + " + getString(R.string.local_epg_label, Urls.maskText(p.localEpg)) else base
        }
        val addr = Urls.displayAddress(p.baseUrl, p.m3uUrl, p.epgUrl)
        return if (p.localEpg.isNotBlank()) addr + " + " + getString(R.string.local_epg_label, Urls.maskText(p.localEpg)) else addr
    }
}
