package com.touchrs.app.model

import kotlinx.serialization.Serializable
import kotlin.math.pow

/**
 * Response curve mapping normalized speed [0..1] to normalized stick deflection [0..1].
 */
@Serializable
enum class ResponseCurve(val labelZh: String, val descriptionZh: String) {
    LINEAR("线性", "速度与摇杆偏转成正比，手感直接"),
    POWER("幂函数 (Gamma)", "微调精准、快速滑动拉满，适合 FPS 瞄准"),
    S_CURVE("S 型曲线", "低速柔和、中段敏捷、高速平滑饱和");

    /**
     * Evaluates the curve for normalized input x in [0..1].
     * @param exponent Controls curvature (0.4f..3.0f, default 1.5f).
     */
    fun evaluate(x: Float, exponent: Float): Float {
        val clamped = x.coerceIn(0f, 1f)
        val exp = exponent.coerceIn(0.4f, 3.0f)
        return when (this) {
            LINEAR -> clamped
            POWER -> clamped.toDouble().pow(exp.toDouble()).toFloat().coerceIn(0f, 1f)
            S_CURVE -> {
                // Smooth symmetric S-curve controlled by exponent (>= 1 makes steeper center, < 1 flattens)
                if (clamped <= 0f) 0f
                else if (clamped >= 1f) 1f
                else {
                    val p = exp.toDouble()
                    val a = clamped.toDouble().pow(p)
                    val b = (1.0 - clamped.toDouble()).pow(p)
                    (a / (a + b)).toFloat().coerceIn(0f, 1f)
                }
            }
        }
    }
}
