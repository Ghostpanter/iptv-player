package com.ghostpanter.jsottplayer.ui

import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.appcompat.app.AppCompatActivity
import com.ghostpanter.jsottplayer.PlayerApp

/**
 * Entry point kept for compatibility. The guide is always shown as a translucent
 * overlay on [PlayerActivity] so live video keeps playing behind it (t101).
 */
class EpgActivity : AppCompatActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val playlistId = intent.getStringExtra(EXTRA_PLAYLIST) ?: return finish()
        val channelKey = intent.getStringExtra(EXTRA_CHANNEL)
        val catalog = PlayerApp.instance.catalog
        val channels = catalog.loadChannels(playlistId)
        if (channels.isEmpty()) return finish()
        val start = channelKey?.takeIf { key -> channels.any { it.key == key } } ?: channels.first().key
        startActivity(
            PlayerActivity.intent(
                this,
                playlistId,
                start,
                channels.map { it.key },
                showEpg = true
            )
        )
        finish()
    }

    companion object {
        private const val EXTRA_PLAYLIST = "playlist"
        private const val EXTRA_CHANNEL = "channel"

        fun intent(context: Context, playlistId: String, channelKey: String?): Intent {
            return Intent(context, EpgActivity::class.java)
                .putExtra(EXTRA_PLAYLIST, playlistId)
                .putExtra(EXTRA_CHANNEL, channelKey)
        }
    }
}
