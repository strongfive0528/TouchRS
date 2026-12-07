package com.touchrs.app

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.touchrs.app.overlay.OverlayRuntimeState
import com.touchrs.app.ui.FullscreenTouchPadView
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch

/**
 * Dedicated immersive fullscreen touchpad Activity for dual-screen Android handhelds.
 * Drives the Shizuku uinput virtual right stick directly without needing an overlay window.
 * Exit via 3-finger long-press.
 */
class FullscreenTouchPadActivity : ComponentActivity() {

    private lateinit var padView: FullscreenTouchPadView
    private var ownsGamepad = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            window.attributes = window.attributes.apply {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }
        hideSystemBars()

        val app = TouchRsApp.instance
        val profile = app.profileRepository.activeProfile.value
        val settings = app.profileRepository.settings.value

        padView = FullscreenTouchPadView(
            context = this,
            initialParams = profile.params,
            backgroundPath = settings.fullscreenBackgroundPath,
            backgroundDim = settings.fullscreenBackgroundDim,
            onStickOutput = { output ->
                OverlayRuntimeState.updateLiveStick(output)
                app.gamepadBackend.setRightStick(output.toShortX(), output.toShortY())
            },
            onExitRequested = {
                performExitHaptic()
                finish()
            },
        )
        setContentView(padView)

        lifecycleScope.launch {
            app.profileRepository.activeProfile.collectLatest { p ->
                val s = app.profileRepository.settings.value
                padView.updateConfig(p.params, s.fullscreenBackgroundPath, s.fullscreenBackgroundDim)
                ensureBackendReady()
            }
        }
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        ensureBackendReady()
    }

    override fun onPause() {
        padView.forceZero()
        TouchRsApp.instance.gamepadBackend.zeroRightStick()
        super.onPause()
    }

    override fun onDestroy() {
        TouchRsApp.instance.gamepadBackend.zeroRightStick()
        if (ownsGamepad && !OverlayRuntimeState.serviceRunning.value) {
            TouchRsApp.instance.gamepadBackend.releaseVirtualGamepad()
        }
        super.onDestroy()
    }

    private fun ensureBackendReady() {
        val app = TouchRsApp.instance
        val profile = app.profileRepository.activeProfile.value
        val settings = app.profileRepository.settings.value
        if (!OverlayRuntimeState.serviceRunning.value) {
            ownsGamepad = true
        }
        app.gamepadBackend.setPhysicalBridge(
            settings.mergePhysicalGamepad,
            settings.grabPhysicalGamepad,
        )
        app.gamepadBackend.ensureVirtualGamepad(profile.params.axisMode)
    }

    private fun hideSystemBars() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        val controller = WindowInsetsControllerCompat(window, window.decorView)
        controller.hide(WindowInsetsCompat.Type.systemBars())
        controller.systemBarsBehavior =
            WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
    }

    private fun performExitHaptic() {
        if (!TouchRsApp.instance.profileRepository.settings.value.hapticFeedbackEnabled) return
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(VIBRATOR_SERVICE) as Vibrator
            }
            vibrator.vibrate(VibrationEffect.createOneShot(30L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    companion object {
        fun launch(context: Context) {
            val intent = Intent(context, FullscreenTouchPadActivity::class.java)
            context.startActivity(intent)
        }
    }
}
