package com.touchrs.app

import android.app.Application
import com.touchrs.app.data.ProfileRepository
import com.touchrs.app.gamepad.ShizukuGamepadBackend

class TouchRsApp : Application() {

    lateinit var profileRepository: ProfileRepository
        private set

    lateinit var gamepadBackend: ShizukuGamepadBackend
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        profileRepository = ProfileRepository(this)
        gamepadBackend = ShizukuGamepadBackend(this)
    }

    companion object {
        lateinit var instance: TouchRsApp
            private set
    }
}
