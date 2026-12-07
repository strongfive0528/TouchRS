package com.touchrs.app.model

import kotlinx.serialization.Serializable

@Serializable
enum class GamepadAxisMode(val nativeValue: Int, val labelZh: String, val descriptionZh: String) {
    XBOX_Z_RZ(
        nativeValue = 0,
        labelZh = "Xbox One S 标准 (推荐)",
        descriptionZh = "使用 ABS_Z / ABS_RZ 映射右摇杆，原生适配 Moonlight 与 Steam Link"
    ),
    GENERIC_RX_RY(
        nativeValue = 1,
        labelZh = "通用手柄 (RX / RY)",
        descriptionZh = "使用 ABS_RX / ABS_RY 映射右摇杆，适用于部分特殊游戏或模拟器"
    )
}

/**
 * Velocity-to-right-stick mapping and overlay visual parameters.
 */
@Serializable
data class InputParams(
    /** Output gain multiplier (0.2f .. 3.0f). */
    val sensitivity: Float = 1.0f,
    /** Minimum finger speed (dp/s) below which stick stays at 0 (deadzone threshold). */
    val minVelocityDpPerSec: Float = 25f,
    /** Finger speed (dp/s) corresponding to full stick deflection (before sensitivity). */
    val maxVelocityDpPerSec: Float = 900f,
    /** Curve shape mapping normalized speed to deflection. */
    val responseCurve: ResponseCurve = ResponseCurve.POWER,
    /** Curve exponent (0.4f .. 3.0f). For POWER > 1 gives finer slow aim; < 1 boosts slow aim. */
    val curveExponent: Float = 1.45f,
    /** EMA smoothing factor (0.15f = very smooth, 1.0f = raw/instant). */
    val smoothingAlpha: Float = 0.42f,
    /** Time (ms) without movement before stick reliably returns to 0 while finger is still down. */
    val idleZeroTimeoutMs: Long = 45L,
    /** Invert horizontal right-stick output. */
    val invertX: Boolean = false,
    /** Invert vertical right-stick output. */
    val invertY: Boolean = false,
    /** Overlay touch area visual opacity (0.0f = fully invisible, 0.8f = semi-opaque). */
    val overlayOpacity: Float = 0.16f,
    /** Overlay touch area RGB color (defaults to neutral gray #8E9196, alpha handled separately). */
    val overlayColorRgb: Int = 0xFF8E9196.toInt(),
    /** Show live directional indicator when touching the overlay area. */
    val showTouchFeedback: Boolean = true,
    /** Virtual gamepad right-stick axis mapping mode. */
    val axisMode: GamepadAxisMode = GamepadAxisMode.XBOX_Z_RZ,
)
