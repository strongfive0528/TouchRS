package com.touchrs.app.model

import kotlinx.serialization.Serializable

@Serializable
data class GameProfile(
    val id: String,
    val name: String,
    val region: TouchRegion = TouchRegion.RIGHT_HALF,
    val params: InputParams = InputParams(),
    val screenshotPath: String? = null,
    val updatedAt: Long = System.currentTimeMillis(),
)

@Serializable
data class AppSettings(
    val activeProfileId: String = "default",
    val floatingBallNormX: Float = 0.92f,
    val floatingBallNormY: Float = 0.18f,
    val volumeUpToggleEnabled: Boolean = true,
    val volumeUpConsumeEvent: Boolean = true,
    val hapticFeedbackEnabled: Boolean = true,
    val mergePhysicalGamepad: Boolean = false,
    val grabPhysicalGamepad: Boolean = true,
    val fullscreenBackgroundPath: String? = null,
    val fullscreenBackgroundDim: Float = 0.25f,
    val useDynamicColor: Boolean = false,
    val themeSeedColorRgb: Int = 0xFF006874.toInt(),
)

@Serializable
data class StoredConfig(
    val profiles: List<GameProfile>,
    val settings: AppSettings,
)
