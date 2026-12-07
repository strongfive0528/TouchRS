package com.touchrs.app.gamepad

import android.os.Bundle
import rikka.shizuku.ShizukuProvider

/**
 * Serializes ShizukuProvider.call() to prevent concurrent sendBinder race conditions
 * observed in Shizuku v13 when multiple binder threads deliver the binder simultaneously.
 */
class TouchRsShizukuProvider : ShizukuProvider() {

    @Synchronized
    override fun call(method: String, arg: String?, extras: Bundle?): Bundle? {
        return super.call(method, arg, extras)
    }
}
