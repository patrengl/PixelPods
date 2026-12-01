package de.pixelpods

import android.app.Application
import de.pixelpods.core.repository.PodsRepository

class PixelPodsApp : Application() {

    lateinit var repository: PodsRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = PodsRepository(this)
    }
}
