package com.touchrs.app.data

import android.content.Context
import android.net.Uri
import android.util.Log
import com.touchrs.app.model.AppSettings
import com.touchrs.app.model.GameProfile
import com.touchrs.app.model.InputParams
import com.touchrs.app.model.ResponseCurve
import com.touchrs.app.model.StoredConfig
import com.touchrs.app.model.TouchRegion
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.util.UUID

/**
 * Local JSON-backed repository for game profiles, app settings, and imported screenshots.
 */
class ProfileRepository(context: Context) {

    private val appContext = context.applicationContext
    private val configFile = File(appContext.filesDir, "touchrs_config.json")
    private val screenshotsDir = File(appContext.filesDir, "screenshots").apply { mkdirs() }
    private val backgroundsDir = File(appContext.filesDir, "backgrounds").apply { mkdirs() }

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private val _profiles = MutableStateFlow<List<GameProfile>>(emptyList())
    val profiles: StateFlow<List<GameProfile>> = _profiles.asStateFlow()

    private val _settings = MutableStateFlow(AppSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private val _activeProfile = MutableStateFlow(defaultProfiles().first())
    val activeProfile: StateFlow<GameProfile> = _activeProfile.asStateFlow()

    init {
        load()
    }

    @Synchronized
    private fun load() {
        val loaded = runCatching {
            if (configFile.isFile) {
                json.decodeFromString<StoredConfig>(configFile.readText(Charsets.UTF_8))
            } else {
                null
            }
        }.onFailure {
            Log.w(TAG, "读取配置失败，恢复默认配置", it)
        }.getOrNull()

        val initialProfiles = loaded?.profiles?.takeIf { it.isNotEmpty() } ?: defaultProfiles()
        val initialSettings = loaded?.settings ?: AppSettings(activeProfileId = initialProfiles.first().id)
        val active = initialProfiles.find { it.id == initialSettings.activeProfileId } ?: initialProfiles.first()

        _profiles.value = initialProfiles
        _settings.value = initialSettings.copy(activeProfileId = active.id)
        _activeProfile.value = active

        if (loaded == null) {
            persistLocked()
        }
    }

    @Synchronized
    private fun persistLocked() {
        runCatching {
            val payload = StoredConfig(
                profiles = _profiles.value,
                settings = _settings.value,
            )
            val tmp = File(configFile.parentFile, "${configFile.name}.tmp")
            tmp.writeText(json.encodeToString(payload), Charsets.UTF_8)
            if (!tmp.renameTo(configFile)) {
                configFile.writeText(tmp.readText(Charsets.UTF_8), Charsets.UTF_8)
                tmp.delete()
            }
        }.onFailure {
            Log.e(TAG, "保存配置失败", it)
        }
    }

    @Synchronized
    fun selectProfile(profileId: String) {
        val target = _profiles.value.find { it.id == profileId } ?: return
        _settings.value = _settings.value.copy(activeProfileId = target.id)
        _activeProfile.value = target
        persistLocked()
    }

    @Synchronized
    fun updateActiveProfile(transform: (GameProfile) -> GameProfile) {
        val current = _activeProfile.value
        val updated = transform(current).copy(
            region = transform(current).region.normalized(),
            updatedAt = System.currentTimeMillis(),
        )
        _profiles.value = _profiles.value.map { if (it.id == updated.id) updated else it }
        _activeProfile.value = updated
        persistLocked()
    }

    @Synchronized
    fun createProfile(name: String, copyFrom: GameProfile? = null): GameProfile {
        val trimmed = name.trim().ifEmpty { "新游戏配置" }
        val base = copyFrom ?: _activeProfile.value
        val created = base.copy(
            id = UUID.randomUUID().toString(),
            name = trimmed,
            screenshotPath = null,
            updatedAt = System.currentTimeMillis(),
        )
        _profiles.value = _profiles.value + created
        _settings.value = _settings.value.copy(activeProfileId = created.id)
        _activeProfile.value = created
        persistLocked()
        return created
    }

    @Synchronized
    fun renameProfile(profileId: String, newName: String) {
        val trimmed = newName.trim()
        if (trimmed.isEmpty()) return
        _profiles.value = _profiles.value.map {
            if (it.id == profileId) it.copy(name = trimmed, updatedAt = System.currentTimeMillis()) else it
        }
        if (_activeProfile.value.id == profileId) {
            _activeProfile.value = _activeProfile.value.copy(name = trimmed)
        }
        persistLocked()
    }

    @Synchronized
    fun deleteProfile(profileId: String): Boolean {
        if (_profiles.value.size <= 1) return false
        val removed = _profiles.value.find { it.id == profileId } ?: return false
        removed.screenshotPath?.let { runCatching { File(it).delete() } }
        val remaining = _profiles.value.filterNot { it.id == profileId }
        _profiles.value = remaining
        if (_activeProfile.value.id == profileId) {
            val next = remaining.first()
            _activeProfile.value = next
            _settings.value = _settings.value.copy(activeProfileId = next.id)
        }
        persistLocked()
        return true
    }

    @Synchronized
    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        _settings.value = transform(_settings.value)
        persistLocked()
    }

    /**
     * Copies a user-selected screenshot URI into app-private storage for the active profile.
     */
    fun importScreenshotForActiveProfile(uri: Uri): String? {
        val profileId = _activeProfile.value.id
        val outFile = File(screenshotsDir, "shot_${profileId}_${System.currentTimeMillis()}.jpg")
        return runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return null

            val oldPath = _activeProfile.value.screenshotPath
            updateActiveProfile { it.copy(screenshotPath = outFile.absolutePath) }
            if (oldPath != null && oldPath != outFile.absolutePath) {
                runCatching { File(oldPath).delete() }
            }
            outFile.absolutePath
        }.onFailure {
            Log.e(TAG, "导入截图失败", it)
            outFile.delete()
        }.getOrNull()
    }

    fun clearScreenshotForActiveProfile() {
        val oldPath = _activeProfile.value.screenshotPath
        updateActiveProfile { it.copy(screenshotPath = null) }
        if (oldPath != null) {
            runCatching { File(oldPath).delete() }
        }
    }

    /**
     * Copies a user-selected custom background image into app-private storage for fullscreen touchpad mode.
     */
    fun importFullscreenBackground(uri: Uri): String? {
        val outFile = File(backgroundsDir, "bg_${System.currentTimeMillis()}.jpg")
        return runCatching {
            appContext.contentResolver.openInputStream(uri)?.use { input ->
                outFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            } ?: return null

            val oldPath = _settings.value.fullscreenBackgroundPath
            updateSettings { it.copy(fullscreenBackgroundPath = outFile.absolutePath) }
            if (oldPath != null && oldPath != outFile.absolutePath) {
                runCatching { File(oldPath).delete() }
            }
            outFile.absolutePath
        }.onFailure {
            Log.e(TAG, "导入全屏背景失败", it)
            outFile.delete()
        }.getOrNull()
    }

    fun clearFullscreenBackground() {
        val oldPath = _settings.value.fullscreenBackgroundPath
        updateSettings { it.copy(fullscreenBackgroundPath = null) }
        if (oldPath != null) {
            runCatching { File(oldPath).delete() }
        }
    }

    companion object {
        private const val TAG = "TouchRS_Repo"

        fun defaultProfiles(): List<GameProfile> = listOf(
            GameProfile(
                id = "default",
                name = "默认右摇杆",
                region = TouchRegion.RIGHT_HALF,
                params = InputParams(
                    sensitivity = 1.0f,
                    minVelocityDpPerSec = 25f,
                    maxVelocityDpPerSec = 900f,
                    responseCurve = ResponseCurve.POWER,
                    curveExponent = 1.45f,
                    smoothingAlpha = 0.42f,
                    idleZeroTimeoutMs = 45L,
                ),
            ),
            GameProfile(
                id = "fps_aim",
                name = "FPS 精准瞄准",
                region = TouchRegion(0.46f, 0.10f, 0.96f, 0.88f),
                params = InputParams(
                    sensitivity = 1.15f,
                    minVelocityDpPerSec = 18f,
                    maxVelocityDpPerSec = 800f,
                    responseCurve = ResponseCurve.POWER,
                    curveExponent = 1.75f,
                    smoothingAlpha = 0.50f,
                    idleZeroTimeoutMs = 35L,
                ),
            ),
            GameProfile(
                id = "action_camera",
                name = "动作游戏平稳视角",
                region = TouchRegion.BOTTOM_RIGHT,
                params = InputParams(
                    sensitivity = 0.90f,
                    minVelocityDpPerSec = 30f,
                    maxVelocityDpPerSec = 1050f,
                    responseCurve = ResponseCurve.S_CURVE,
                    curveExponent = 1.40f,
                    smoothingAlpha = 0.32f,
                    idleZeroTimeoutMs = 55L,
                ),
            ),
        )
    }
}
