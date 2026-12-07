package com.ghostpanter.jsottplayer

import androidx.multidex.MultiDexApplication
import com.ghostpanter.jsottplayer.data.CatalogRepository
import com.ghostpanter.jsottplayer.util.TlsCompat

class PlayerApp : MultiDexApplication() {
    lateinit var catalog: CatalogRepository
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        TlsCompat.install()
        catalog = CatalogRepository(this)
    }

    companion object {
        lateinit var instance: PlayerApp
            private set
    }
}
