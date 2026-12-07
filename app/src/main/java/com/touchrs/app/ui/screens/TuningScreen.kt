package com.touchrs.app.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.touchrs.app.input.StickOutput
import com.touchrs.app.input.TouchVelocityMapper
import com.touchrs.app.model.GamepadAxisMode
import com.touchrs.app.model.ResponseCurve
import com.touchrs.app.ui.MainViewModel
import com.touchrs.app.ui.components.FullColorPickerDialog
import com.touchrs.app.ui.components.StickVisualizer
import kotlinx.coroutines.delay
import java.util.Locale
import kotlin.math.roundToLong

@Composable
fun TuningScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier,
) {
    val activeProfile by viewModel.activeProfile.collectAsStateWithLifecycle()
    val params = activeProfile.params
    val latestParams by rememberUpdatedState(params)
    val density = LocalDensity.current.density

    val testMapper = remember { TouchVelocityMapper() }
    var testStick by remember { mutableStateOf(StickOutput.ZERO) }
    var testTouching by remember { mutableStateOf(false) }
    var showOverlayColorPicker by remember { mutableStateOf(false) }

    // Idle zeroing watchdog for the in-app live test pad
    LaunchedEffect(testTouching) {
        while (testTouching) {
            delay(16L)
            val out = testMapper.checkIdle(SystemClock.uptimeMillis(), latestParams)
            if (out != testStick) {
                testStick = out
                viewModel.sendTestStickToBackend(out)
            }
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        item {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(
                    text = "手感与速度映射调校 · ${activeProfile.name}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "手指移动速度（一阶导数）直接映射为右摇杆偏转。可在下方实时试滑并观察曲线与偏转反馈。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // In-app live test pad + visualizer
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.spacedBy(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .height(148.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .background(MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f))
                            .pointerInput(Unit) {
                                awaitEachGesture {
                                    val down = awaitFirstDown(requireUnconsumed = false)
                                    testTouching = true
                                    val downOut = testMapper.onTouchDown(
                                        down.position.x,
                                        down.position.y,
                                        down.uptimeMillis,
                                    )
                                    testStick = downOut
                                    viewModel.sendTestStickToBackend(downOut)

                                    while (true) {
                                        val event = awaitPointerEvent()
                                        val change = event.changes.firstOrNull { it.id == down.id }
                                        if (change == null || !change.pressed) {
                                            break
                                        }
                                        change.consume()
                                        val out = testMapper.onTouchSample(
                                            xPx = change.position.x,
                                            yPx = change.position.y,
                                            timeMs = change.uptimeMillis,
                                            density = density,
                                            params = latestParams,
                                        )
                                        testStick = out
                                        viewModel.sendTestStickToBackend(out)
                                    }

                                    testTouching = false
                                    val zero = testMapper.onTouchUp()
                                    testStick = zero
                                    viewModel.sendTestStickToBackend(zero)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = if (testTouching) "滑动中..." else "在此区域试滑",
                                style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.onSecondaryContainer,
                            )
                            Text(
                                text = "测试速度 → 右摇杆映射",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.75f),
                            )
                        }
                    }

                    StickVisualizer(stick = testStick, size = 112.dp)
                }
            }
        }

        // Response curve selector + preview graph
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "响应曲线",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ResponseCurve.entries.forEach { curve ->
                            FilterChip(
                                selected = params.responseCurve == curve,
                                onClick = {
                                    viewModel.updateParams { it.copy(responseCurve = curve) }
                                },
                                label = { Text(curve.labelZh) },
                            )
                        }
                    }
                    Text(
                        text = params.responseCurve.descriptionZh,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    // Curve canvas
                    val curveColor = MaterialTheme.colorScheme.primary
                    val gridColor = MaterialTheme.colorScheme.outlineVariant
                    Canvas(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(120.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerLow)
                            .padding(12.dp),
                    ) {
                        val w = size.width
                        val h = size.height

                        // Axes & diagonal reference
                        drawLine(gridColor, Offset(0f, h), Offset(w, h), 1.dp.toPx())
                        drawLine(gridColor, Offset(0f, 0f), Offset(0f, h), 1.dp.toPx())
                        drawLine(gridColor.copy(alpha = 0.5f), Offset(0f, h), Offset(w, 0f), 1.dp.toPx())

                        val path = Path()
                        val steps = 64
                        for (i in 0..steps) {
                            val xNorm = i.toFloat() / steps
                            val yNorm = (params.responseCurve.evaluate(xNorm, params.curveExponent) * params.sensitivity)
                                .coerceIn(0f, 1f)
                            val px = xNorm * w
                            val py = h - yNorm * h
                            if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                        }
                        drawPath(
                            path = path,
                            color = curveColor,
                            style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round),
                        )
                    }
                }
            }
        }

        // Core sliders
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "核心输入参数",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                    )

                    ParamSlider(
                        label = "输出灵敏度",
                        valueText = String.format(Locale.US, "%.2fx", params.sensitivity),
                        value = params.sensitivity,
                        range = 0.25f..2.5f,
                        onValueChange = { v -> viewModel.updateParams { it.copy(sensitivity = v) } },
                    )

                    ParamSlider(
                        label = "启动速度阈值（死区）",
                        valueText = String.format(Locale.US, "%.0f dp/s", params.minVelocityDpPerSec),
                        value = params.minVelocityDpPerSec,
                        range = 0f..150f,
                        onValueChange = { v -> viewModel.updateParams { it.copy(minVelocityDpPerSec = v) } },
                    )

                    ParamSlider(
                        label = "满偏转速度阈值",
                        valueText = String.format(Locale.US, "%.0f dp/s", params.maxVelocityDpPerSec),
                        value = params.maxVelocityDpPerSec,
                        range = 250f..2000f,
                        onValueChange = { v -> viewModel.updateParams { it.copy(maxVelocityDpPerSec = v) } },
                    )

                    if (params.responseCurve != ResponseCurve.LINEAR) {
                        ParamSlider(
                            label = "曲线指数 (Gamma)",
                            valueText = String.format(Locale.US, "%.2f", params.curveExponent),
                            value = params.curveExponent,
                            range = 0.5f..2.8f,
                            onValueChange = { v -> viewModel.updateParams { it.copy(curveExponent = v) } },
                        )
                    }

                    ParamSlider(
                        label = "速度平滑系数 (EMA)",
                        valueText = String.format(Locale.US, "%.2f", params.smoothingAlpha),
                        value = params.smoothingAlpha,
                        range = 0.15f..1.0f,
                        onValueChange = { v -> viewModel.updateParams { it.copy(smoothingAlpha = v) } },
                    )

                    ParamSlider(
                        label = "停顿归零超时",
                        valueText = "${params.idleZeroTimeoutMs} ms",
                        value = params.idleZeroTimeoutMs.toFloat(),
                        range = 20f..120f,
                        onValueChange = { v ->
                            viewModel.updateParams { it.copy(idleZeroTimeoutMs = v.roundToLong()) }
                        },
                    )
                }
            }
        }

        // Visuals, inversion, and compatibility
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "方向、外观与串流兼容性",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                    )

                    // Independent overlay color control (pure RGB/HSV, separate from opacity)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(28.dp)
                                    .clip(CircleShape)
                                    .background(Color(params.overlayColorRgb or (0xFF shl 24)))
                                    .border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
                            )
                            Column {
                                Text(text = "悬浮触摸板颜色", style = MaterialTheme.typography.bodyLarge)
                                Text(
                                    text = String.format(Locale.US, "当前色值 #%06X（默认灰色）", params.overlayColorRgb and 0xFFFFFF),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                        OutlinedButton(
                            onClick = { showOverlayColorPicker = true },
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                        ) {
                            Text("取色")
                        }
                    }

                    // Independent overlay opacity control
                    ParamSlider(
                        label = "悬浮触摸板透明度",
                        valueText = String.format(Locale.US, "%.0f%%", params.overlayOpacity * 100f),
                        value = params.overlayOpacity,
                        range = 0f..0.80f,
                        onValueChange = { v -> viewModel.updateParams { it.copy(overlayOpacity = v) } },
                    )

                    SwitchRow(
                        title = "显示触摸方向反馈",
                        subtitle = "滑动时在指尖附近绘制轻量方向指示器",
                        checked = params.showTouchFeedback,
                        onCheckedChange = { v -> viewModel.updateParams { it.copy(showTouchFeedback = v) } },
                    )

                    SwitchRow(
                        title = "反转水平轴 (X)",
                        subtitle = "向右滑动输出左偏转",
                        checked = params.invertX,
                        onCheckedChange = { v -> viewModel.updateParams { it.copy(invertX = v) } },
                    )

                    SwitchRow(
                        title = "反转垂直轴 (Y)",
                        subtitle = "向下滑动输出上偏转（反转俯仰视角）",
                        checked = params.invertY,
                        onCheckedChange = { v -> viewModel.updateParams { it.copy(invertY = v) } },
                    )

                    HorizontalDivider()

                    Text(
                        text = "虚拟手柄右摇杆轴映射",
                        style = MaterialTheme.typography.titleSmall,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GamepadAxisMode.entries.forEach { mode ->
                            FilterChip(
                                selected = params.axisMode == mode,
                                onClick = { viewModel.updateParams { it.copy(axisMode = mode) } },
                                label = { Text(mode.labelZh) },
                            )
                        }
                    }
                    Text(
                        text = params.axisMode.descriptionZh,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }

    if (showOverlayColorPicker) {
        FullColorPickerDialog(
            title = "选择悬浮触摸板颜色",
            initialColorRgb = params.overlayColorRgb,
            onDismiss = { showOverlayColorPicker = false },
            onConfirm = { pickedRgb ->
                viewModel.updateParams { it.copy(overlayColorRgb = pickedRgb) }
                showOverlayColorPicker = false
            },
        )
    }
}

@Composable
private fun ParamSlider(
    label: String,
    valueText: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    onValueChange: (Float) -> Unit,
) {
    Column {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(text = label, style = MaterialTheme.typography.bodyMedium)
            Text(
                text = valueText,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
                fontWeight = FontWeight.Medium,
            )
        }
        Slider(
            value = value.coerceIn(range.start, range.endInclusive),
            onValueChange = onValueChange,
            valueRange = range,
        )
    }
}

@Composable
private fun SwitchRow(
    title: String,
    subtitle: String,
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(text = title, style = MaterialTheme.typography.bodyLarge)
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = checked, onCheckedChange = onCheckedChange)
    }
}
