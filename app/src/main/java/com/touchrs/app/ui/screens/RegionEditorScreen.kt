package com.touchrs.app.ui.screens

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.touchrs.app.model.TouchRegion
import com.touchrs.app.ui.MainViewModel
import java.io.File
import java.util.Locale
import kotlin.math.hypot

private enum class DragHandle {
    NONE, MOVE, TOP_LEFT, TOP_RIGHT, BOTTOM_LEFT, BOTTOM_RIGHT, DRAW_NEW
}

@Composable
fun RegionEditorScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier,
) {
    val activeProfile by viewModel.activeProfile.collectAsStateWithLifecycle()
    var editRegion by remember(activeProfile.id) { mutableStateOf(activeProfile.region) }
    var drawNewMode by remember { mutableStateOf(false) }

    LaunchedEffect(activeProfile.region) {
        editRegion = activeProfile.region
    }

    val imageBitmap = remember(activeProfile.screenshotPath) {
        activeProfile.screenshotPath?.let { path ->
            val file = File(path)
            if (file.isFile) {
                runCatching {
                    val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeFile(path, opts)
                    var sample = 1
                    while (opts.outWidth / sample > 1920 || opts.outHeight / sample > 1920) {
                        sample *= 2
                    }
                    BitmapFactory.decodeFile(path, BitmapFactory.Options().apply { inSampleSize = sample })
                        ?.asImageBitmap()
                }.getOrNull()
            } else {
                null
            }
        }
    }

    val aspectRatio = remember(imageBitmap) {
        if (imageBitmap != null && imageBitmap.height > 0) {
            (imageBitmap.width.toFloat() / imageBitmap.height.toFloat()).coerceIn(0.45f, 2.4f)
        } else {
            16f / 9f
        }
    }

    val photoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            viewModel.importScreenshot(uri)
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
                    text = "触摸区域编辑器 · ${activeProfile.name}",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "导入游戏截图后，在画面上拖动或缩放矩形选区。坐标以归一化比例保存，自动适配横竖屏与不同分辨率。",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        // Toolbar: Import screenshot + Draw/Move mode
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                FilledTonalButton(
                    onClick = { photoPicker.launch("image/*") },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null)
                    Spacer(modifier = Modifier.width(6.dp))
                    Text(if (imageBitmap == null) "导入游戏截图" else "更换截图")
                }

                if (imageBitmap != null) {
                    OutlinedButton(onClick = { viewModel.clearScreenshot() }) {
                        Icon(Icons.Rounded.DeleteOutline, contentDescription = null)
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("清除")
                    }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !drawNewMode,
                    onClick = { drawNewMode = false },
                    leadingIcon = { Icon(Icons.Rounded.OpenWith, contentDescription = null) },
                    label = { Text("移动 / 缩放选区") },
                )
                FilterChip(
                    selected = drawNewMode,
                    onClick = { drawNewMode = true },
                    leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                    label = { Text("重新框选") },
                )
            }
        }

        // Interactive Canvas
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                val primaryColor = MaterialTheme.colorScheme.primary
                val surfaceDark = MaterialTheme.colorScheme.surfaceContainerHighest

                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(aspectRatio)
                        .clip(RoundedCornerShape(12.dp))
                        .background(surfaceDark),
                ) {
                    if (imageBitmap != null) {
                        Image(
                            bitmap = imageBitmap,
                            contentDescription = "游戏截图背景",
                            contentScale = ContentScale.FillBounds,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    var activeHandle by remember { mutableStateOf(DragHandle.NONE) }
                    var drawAnchor by remember { mutableStateOf(Offset.Zero) }

                    Canvas(
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(drawNewMode, activeProfile.id) {
                                detectDragGestures(
                                    onDragStart = { start ->
                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        val h = size.height.toFloat().coerceAtLeast(1f)
                                        val nx = (start.x / w).coerceIn(0f, 1f)
                                        val ny = (start.y / h).coerceIn(0f, 1f)

                                        if (drawNewMode) {
                                            activeHandle = DragHandle.DRAW_NEW
                                            drawAnchor = Offset(nx, ny)
                                            return@detectDragGestures
                                        }

                                        val r = editRegion
                                        val hitRadiusPx = 30.dp.toPx()
                                        val tl = Offset(r.left * w, r.top * h)
                                        val tr = Offset(r.right * w, r.top * h)
                                        val bl = Offset(r.left * w, r.bottom * h)
                                        val br = Offset(r.right * w, r.bottom * h)

                                        activeHandle = when {
                                            hypot(start.x - tl.x, start.y - tl.y) <= hitRadiusPx -> DragHandle.TOP_LEFT
                                            hypot(start.x - tr.x, start.y - tr.y) <= hitRadiusPx -> DragHandle.TOP_RIGHT
                                            hypot(start.x - bl.x, start.y - bl.y) <= hitRadiusPx -> DragHandle.BOTTOM_LEFT
                                            hypot(start.x - br.x, start.y - br.y) <= hitRadiusPx -> DragHandle.BOTTOM_RIGHT
                                            nx in r.left..r.right && ny in r.top..r.bottom -> DragHandle.MOVE
                                            else -> DragHandle.NONE
                                        }
                                    },
                                    onDragEnd = {
                                        activeHandle = DragHandle.NONE
                                        viewModel.updateRegion(editRegion)
                                    },
                                    onDragCancel = {
                                        activeHandle = DragHandle.NONE
                                        viewModel.updateRegion(editRegion)
                                    },
                                    onDrag = { change, dragAmount ->
                                        change.consume()
                                        val w = size.width.toFloat().coerceAtLeast(1f)
                                        val h = size.height.toFloat().coerceAtLeast(1f)
                                        val dx = dragAmount.x / w
                                        val dy = dragAmount.y / h
                                        val r = editRegion
                                        val minS = TouchRegion.MIN_SIZE

                                        editRegion = when (activeHandle) {
                                            DragHandle.MOVE -> {
                                                val width = r.right - r.left
                                                val height = r.bottom - r.top
                                                val newLeft = (r.left + dx).coerceIn(0f, 1f - width)
                                                val newTop = (r.top + dy).coerceIn(0f, 1f - height)
                                                TouchRegion(newLeft, newTop, newLeft + width, newTop + height)
                                            }

                                            DragHandle.TOP_LEFT -> TouchRegion(
                                                left = (r.left + dx).coerceIn(0f, r.right - minS),
                                                top = (r.top + dy).coerceIn(0f, r.bottom - minS),
                                                right = r.right,
                                                bottom = r.bottom,
                                            )

                                            DragHandle.TOP_RIGHT -> TouchRegion(
                                                left = r.left,
                                                top = (r.top + dy).coerceIn(0f, r.bottom - minS),
                                                right = (r.right + dx).coerceIn(r.left + minS, 1f),
                                                bottom = r.bottom,
                                            )

                                            DragHandle.BOTTOM_LEFT -> TouchRegion(
                                                left = (r.left + dx).coerceIn(0f, r.right - minS),
                                                top = r.top,
                                                right = r.right,
                                                bottom = (r.bottom + dy).coerceIn(r.top + minS, 1f),
                                            )

                                            DragHandle.BOTTOM_RIGHT -> TouchRegion(
                                                left = r.left,
                                                top = r.top,
                                                right = (r.right + dx).coerceIn(r.left + minS, 1f),
                                                bottom = (r.bottom + dy).coerceIn(r.top + minS, 1f),
                                            )

                                            DragHandle.DRAW_NEW -> {
                                                val cx = (change.position.x / w).coerceIn(0f, 1f)
                                                val cy = (change.position.y / h).coerceIn(0f, 1f)
                                                TouchRegion(drawAnchor.x, drawAnchor.y, cx, cy).normalized()
                                            }

                                            DragHandle.NONE -> r
                                        }
                                    },
                                )
                            }
                    ) {
                        val w = size.width
                        val h = size.height

                        // Subtle background grid when no screenshot is loaded
                        if (imageBitmap == null) {
                            val gridColor = Color.White.copy(alpha = 0.08f)
                            for (i in 1..3) {
                                drawLine(gridColor, Offset(w * i / 4f, 0f), Offset(w * i / 4f, h), 1.dp.toPx())
                                drawLine(gridColor, Offset(0f, h * i / 4f), Offset(w, h * i / 4f), 1.dp.toPx())
                            }
                        }

                        // Dim outside mask
                        val rx = editRegion.left * w
                        val ry = editRegion.top * h
                        val rw = (editRegion.right - editRegion.left) * w
                        val rh = (editRegion.bottom - editRegion.top) * h
                        val maskColor = Color.Black.copy(alpha = 0.35f)
                        drawRect(maskColor, Offset(0f, 0f), Size(w, ry))
                        drawRect(maskColor, Offset(0f, ry + rh), Size(w, h - (ry + rh)))
                        drawRect(maskColor, Offset(0f, ry), Size(rx, rh))
                        drawRect(maskColor, Offset(rx + rw, ry), Size(w - (rx + rw), rh))

                        // Selection fill & border
                        drawRect(
                            color = primaryColor.copy(alpha = 0.22f),
                            topLeft = Offset(rx, ry),
                            size = Size(rw, rh),
                        )
                        drawRect(
                            color = primaryColor,
                            topLeft = Offset(rx, ry),
                            size = Size(rw, rh),
                            style = Stroke(width = 2.5.dp.toPx()),
                        )

                        // Corner resize handles
                        val handleRadius = 8.dp.toPx()
                        val corners = listOf(
                            Offset(rx, ry),
                            Offset(rx + rw, ry),
                            Offset(rx, ry + rh),
                            Offset(rx + rw, ry + rh),
                        )
                        corners.forEach { pt ->
                            drawCircle(color = Color.White, radius = handleRadius, center = pt)
                            drawCircle(color = primaryColor, radius = handleRadius - 2.dp.toPx(), center = pt)
                        }
                    }
                }
            }
        }

        // Quick preset regions
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "常用预设区域",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    AssistChip(
                        onClick = {
                            editRegion = TouchRegion.RIGHT_HALF
                            viewModel.updateRegion(editRegion)
                        },
                        label = { Text("右半屏") },
                    )
                    AssistChip(
                        onClick = {
                            editRegion = TouchRegion.BOTTOM_RIGHT
                            viewModel.updateRegion(editRegion)
                        },
                        label = { Text("右下区域") },
                    )
                    AssistChip(
                        onClick = {
                            editRegion = TouchRegion.RIGHT_STRIP
                            viewModel.updateRegion(editRegion)
                        },
                        label = { Text("右侧窄条") },
                    )
                }
            }
        }

        // Normalized coordinate readout card
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    CoordStat("左边界 X", editRegion.left)
                    CoordStat("上边界 Y", editRegion.top)
                    CoordStat("宽度 W", editRegion.width)
                    CoordStat("高度 H", editRegion.height)
                }
            }
        }
    }
}

@Composable
private fun CoordStat(label: String, value: Float) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            text = String.format(Locale.US, "%.1f%%", value * 100f),
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}
