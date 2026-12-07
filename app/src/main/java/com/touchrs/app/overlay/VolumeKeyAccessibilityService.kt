package com.touchrs.app.overlay

import android.accessibilityservice.AccessibilityService
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import com.touchrs.app.TouchRsApp

/**
 * Optional AccessibilityService that intercepts Volume Up key presses to quickly toggle
 * the TouchRS overlay touchpad on/off without stealing focus from Moonlight or Steam Link.
 */
class VolumeKeyAccessibilityService : AccessibilityService() {

    override fun onServiceConnected() {
        super.onServiceConnected()
        OverlayRuntimeState.setAccessibilityActive(true)
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // Not used; we only filter hardware key events.
    }

    override fun onInterrupt() {
        // No-op
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.keyCode != KeyEvent.KEYCODE_VOLUME_UP) {
            return super.onKeyEvent(event)
        }

        val settings = TouchRsApp.instance.profileRepository.settings.value
        if (!settings.volumeUpToggleEnabled || !OverlayRuntimeState.serviceRunning.value) {
            return super.onKeyEvent(event)
        }

        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
            TouchOverlayService.toggleTouchPad(this)
        }
        return settings.volumeUpConsumeEvent
    }

    override fun onDestroy() {
        OverlayRuntimeState.setAccessibilityActive(false)
        super.onDestroy()
    }
}
