package com.livepixel.app

import android.app.Application
import com.livepixel.app.data.BundleArchiver
import com.livepixel.app.data.PresetDatabase
import com.livepixel.app.data.PresetRepository
import com.livepixel.app.pixelfx.SpriteSheetCatalog

class LivePixelApp : Application() {
    lateinit var catalog: SpriteSheetCatalog
        private set
    lateinit var repository: PresetRepository
        private set
    lateinit var archiver: BundleArchiver
        private set

    override fun onCreate() {
        super.onCreate()
        catalog = SpriteSheetCatalog(this)
        val db = PresetDatabase.getInstance(this)
        repository = PresetRepository(this, db.presetDao(), catalog)
        archiver = BundleArchiver(this, repository)
    }
}
