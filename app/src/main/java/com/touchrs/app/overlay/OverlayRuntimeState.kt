package com.touchrs.app.overlay

import com.touchrs.app.input.StickOutput
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Shared runtime state observed by both the Compose UI and overlay services.
 */
object OverlayRuntimeState {

    private val _serviceRunning = MutableStateFlow(false)
    val serviceRunning: StateFlow<Boolean> = _serviceRunning.asStateFlow()

    private val _touchPadEnabled = MutableStateFlow(true)
    val touchPadEnabled: StateFlow<Boolean> = _touchPadEnabled.asStateFlow()

    private val _liveStick = MutableStateFlow(StickOutput.ZERO)
    val liveStick: StateFlow<StickOutput> = _liveStick.asStateFlow()

    private val _accessibilityActive = MutableStateFlow(false)
    val accessibilityActive: StateFlow<Boolean> = _accessibilityActive.asStateFlow()

    fun setServiceRunning(running: Boolean) {
        _serviceRunning.value = running
        if (!running) {
            _liveStick.value = StickOutput.ZERO
        }
    }

    fun setTouchPadEnabled(enabled: Boolean) {
        _touchPadEnabled.value = enabled
        if (!enabled) {
            _liveStick.value = StickOutput.ZERO
        }
    }

    fun updateLiveStick(output: StickOutput) {
        _liveStick.value = output
    }

    fun setAccessibilityActive(active: Boolean) {
        _accessibilityActive.value = active
    }
}
