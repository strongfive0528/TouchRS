package com.touchrs.app.ui

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.lifecycle.AndroidViewModel
import com.touchrs.app.TouchRsApp
import com.touchrs.app.gamepad.GamepadBackendState
import com.touchrs.app.input.StickOutput
import com.touchrs.app.model.AppSettings
import com.touchrs.app.model.GameProfile
import com.touchrs.app.model.InputParams
import com.touchrs.app.model.TouchRegion
import com.touchrs.app.overlay.OverlayRuntimeState
import com.touchrs.app.overlay.TouchOverlayService
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as TouchRsApp
    private val repo = app.profileRepository
    private val backend = app.gamepadBackend

    val profiles: StateFlow<List<GameProfile>> = repo.profiles
    val activeProfile: StateFlow<GameProfile> = repo.activeProfile
    val settings: StateFlow<AppSettings> = repo.settings

    val backendState: StateFlow<GamepadBackendState> = backend.state
    val bridgedDeviceName: StateFlow<String?> = backend.bridgedDeviceName
    val serviceRunning: StateFlow<Boolean> = OverlayRuntimeState.serviceRunning
    val touchPadEnabled: StateFlow<Boolean> = OverlayRuntimeState.touchPadEnabled
    val liveStick: StateFlow<StickOutput> = OverlayRuntimeState.liveStick
    val accessibilityActive: StateFlow<Boolean> = OverlayRuntimeState.accessibilityActive

    private val _hasOverlayPermission = MutableStateFlow(Settings.canDrawOverlays(application))
    val hasOverlayPermission: StateFlow<Boolean> = _hasOverlayPermission.asStateFlow()

    fun refreshPermissionsAndBackend() {
        _hasOverlayPermission.value = Settings.canDrawOverlays(app)
        backend.refreshState()
        backend.refreshBridgedDeviceName()
    }

    fun requestShizukuPermission() {
        backend.requestPermission()
    }

    fun openShizuku(context: Context) {
        backend.openShizukuApp(context)
    }

    fun openOverlayPermissionSettings(context: Context) {
        val intent = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:${context.packageName}")
        ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun openAccessibilitySettings(context: Context) {
        val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        runCatching { context.startActivity(intent) }
    }

    fun startOverlayService(context: Context) {
        if (!Settings.canDrawOverlays(context)) {
            openOverlayPermissionSettings(context)
            return
        }
        TouchOverlayService.start(context)
    }

    fun stopOverlayService(context: Context) {
        TouchOverlayService.stop(context)
    }

    fun toggleTouchPad(context: Context) {
        TouchOverlayService.toggleTouchPad(context)
    }

    fun selectProfile(profileId: String) {
        repo.selectProfile(profileId)
    }

    fun updateRegion(region: TouchRegion) {
        repo.updateActiveProfile { it.copy(region = region.normalized()) }
    }

    fun updateParams(transform: (InputParams) -> InputParams) {
        repo.updateActiveProfile { it.copy(params = transform(it.params)) }
    }

    fun importScreenshot(uri: Uri) {
        repo.importScreenshotForActiveProfile(uri)
    }

    fun clearScreenshot() {
        repo.clearScreenshotForActiveProfile()
    }

    fun importFullscreenBackground(uri: Uri) {
        repo.importFullscreenBackground(uri)
    }

    fun clearFullscreenBackground() {
        repo.clearFullscreenBackground()
    }

    fun createProfile(name: String, copyFrom: GameProfile? = null) {
        repo.createProfile(name, copyFrom)
    }

    fun renameProfile(profileId: String, newName: String) {
        repo.renameProfile(profileId, newName)
    }

    fun deleteProfile(profileId: String): Boolean {
        return repo.deleteProfile(profileId)
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        repo.updateSettings(transform)
    }

    fun sendTestStickToBackend(output: StickOutput) {
        OverlayRuntimeState.updateLiveStick(output)
        if (backend.state.value is GamepadBackendState.Ready) {
            backend.setRightStick(output.toShortX(), output.toShortY())
        }
    }
}
