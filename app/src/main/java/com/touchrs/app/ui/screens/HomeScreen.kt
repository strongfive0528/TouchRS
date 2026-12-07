package com.touchrs.app.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AccessibilityNew
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Gamepad
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.touchrs.app.FullscreenTouchPadActivity
import com.touchrs.app.gamepad.GamepadBackendState
import com.touchrs.app.ui.MainViewModel
import com.touchrs.app.ui.components.StickVisualizer
import java.util.Locale

@Composable
fun HomeScreen(
    viewModel: MainViewModel,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val profiles by viewModel.profiles.collectAsStateWithLifecycle()
    val activeProfile by viewModel.activeProfile.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val backendState by viewModel.backendState.collectAsStateWithLifecycle()
    val bridgedDeviceName by viewModel.bridgedDeviceName.collectAsStateWithLifecycle()
    val serviceRunning by viewModel.serviceRunning.collectAsStateWithLifecycle()
    val touchPadEnabled by viewModel.touchPadEnabled.collectAsStateWithLifecycle()
    val hasOverlayPermission by viewModel.hasOverlayPermission.collectAsStateWithLifecycle()
    val accessibilityActive by viewModel.accessibilityActive.collectAsStateWithLifecycle()
    val liveStick by viewModel.liveStick.collectAsStateWithLifecycle()

    val bgPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            viewModel.importFullscreenBackground(uri)
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        // Hero control card
        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(
                    containerColor = if (serviceRunning) {
                        MaterialTheme.colorScheme.primaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                ),
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = if (serviceRunning) {
                                    if (touchPadEnabled) "虚拟右摇杆运行中" else "悬浮窗已暂停"
                                } else {
                                    "TouchRS 已就绪"
                                },
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Text(
                                text = "当前配置：${activeProfile.name} · ${activeProfile.params.responseCurve.labelZh}",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        IconButton(onClick = { viewModel.refreshPermissionsAndBackend() }) {
                            Icon(Icons.Rounded.Refresh, contentDescription = "刷新状态")
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        if (!serviceRunning) {
                            Button(
                                onClick = { viewModel.startOverlayService(context) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text("启动悬浮窗与虚拟手柄")
                            }
                        } else {
                            FilledTonalButton(
                                onClick = { viewModel.toggleTouchPad(context) },
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(
                                    if (touchPadEnabled) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                    contentDescription = null,
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(if (touchPadEnabled) "暂停触摸" else "恢复触摸")
                            }
                            Button(
                                onClick = { viewModel.stopOverlayService(context) },
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.error,
                                    contentColor = MaterialTheme.colorScheme.onError,
                                ),
                                modifier = Modifier.weight(1f),
                            ) {
                                Icon(Icons.Rounded.Stop, contentDescription = null)
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("停止服务")
                            }
                        }
                    }
                }
            }
        }

        // Quick profile switcher
        item {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "快速切换游戏配置",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(profiles, key = { it.id }) { profile ->
                        FilterChip(
                            selected = profile.id == activeProfile.id,
                            onClick = { viewModel.selectProfile(profile.id) },
                            label = { Text(profile.name) },
                        )
                    }
                }
            }
        }

        // Fullscreen Touchpad Mode (Dual-screen handhelds)
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            text = "全屏触摸板模式（双屏掌机）",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "无需悬浮窗，将当前屏幕整屏作为虚拟右摇杆触摸板。进入后三指长按即可退出。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Button(
                            onClick = { FullscreenTouchPadActivity.launch(context) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(Icons.Rounded.Fullscreen, contentDescription = null)
                            Spacer(modifier = Modifier.width(6.dp))
                            Text("进入全屏触摸板")
                        }
                        FilledTonalButton(
                            onClick = { bgPicker.launch("image/*") },
                        ) {
                            Icon(Icons.Rounded.Image, contentDescription = null)
                            Spacer(modifier = Modifier.width(4.dp))
                            Text(if (settings.fullscreenBackgroundPath == null) "自定义背景" else "更换背景")
                        }
                    }

                    if (settings.fullscreenBackgroundPath != null) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Text(
                                text = String.format(
                                    Locale.US,
                                    "已设置自定义背景 · 暗化遮罩 %.0f%%",
                                    settings.fullscreenBackgroundDim * 100f,
                                ),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary,
                            )
                            OutlinedButton(
                                onClick = { viewModel.clearFullscreenBackground() },
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                Icon(Icons.Rounded.DeleteOutline, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("清除")
                            }
                        }
                        Slider(
                            value = settings.fullscreenBackgroundDim.coerceIn(0f, 0.75f),
                            onValueChange = { dim ->
                                viewModel.updateSettings { it.copy(fullscreenBackgroundDim = dim) }
                            },
                            valueRange = 0f..0.75f,
                        )
                    }
                }
            }
        }

        // Physical gamepad merge card
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "融合实体手柄输入",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Medium,
                            )
                            Text(
                                text = "将实体手柄按键/左摇杆与 TouchRS 右摇杆合并为单一虚拟手柄，解决部分应用只认单一手柄的问题。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(modifier = Modifier.width(8.dp))
                        Switch(
                            checked = settings.mergePhysicalGamepad,
                            onCheckedChange = { enabled ->
                                viewModel.updateSettings { it.copy(mergePhysicalGamepad = enabled) }
                            },
                        )
                    }

                    if (settings.mergePhysicalGamepad) {
                        HorizontalDivider()
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = "独占接管实体手柄（推荐）",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Medium,
                                )
                                Text(
                                    text = "通过 EVIOCGRAB 阻止实体手柄重复触发按键，停止服务或关闭开关后自动恢复。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            Spacer(modifier = Modifier.width(8.dp))
                            Switch(
                                checked = settings.grabPhysicalGamepad,
                                onCheckedChange = { grab ->
                                    viewModel.updateSettings { it.copy(grabPhysicalGamepad = grab) }
                                },
                            )
                        }

                        val bridgeStatusText = when {
                            !serviceRunning -> "启动悬浮窗后自动扫描并融合已连接的实体手柄"
                            bridgedDeviceName != null -> "已融合：$bridgedDeviceName"
                            else -> "正在等待实体手柄连接（支持热插拔）..."
                        }
                        Text(
                            text = bridgeStatusText,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (bridgedDeviceName != null) {
                                MaterialTheme.colorScheme.primary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
            }
        }

        // System & Permission status card
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text(
                        text = "运行环境与权限检查",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Medium,
                    )

                    // 1. Shizuku
                    val shizukuReady = backendState is GamepadBackendState.Ready ||
                        backendState is GamepadBackendState.BoundIdle
                    StatusActionRow(
                        icon = Icons.Rounded.Gamepad,
                        title = "Shizuku + uinput 虚拟手柄",
                        subtitle = backendState.labelZh,
                        isOk = shizukuReady,
                        actionLabel = when (backendState) {
                            GamepadBackendState.ShizukuNotInstalled -> "下载"
                            GamepadBackendState.ShizukuNotRunning -> "打开"
                            GamepadBackendState.PermissionRequired -> "授权"
                            is GamepadBackendState.Error -> "重试"
                            else -> null
                        },
                        onAction = {
                            when (backendState) {
                                GamepadBackendState.ShizukuNotInstalled,
                                GamepadBackendState.ShizukuNotRunning,
                                -> viewModel.openShizuku(context)

                                GamepadBackendState.PermissionRequired ->
                                    viewModel.requestShizukuPermission()

                                else -> viewModel.refreshPermissionsAndBackend()
                            }
                        },
                    )

                    HorizontalDivider()

                    // 2. Overlay permission
                    StatusActionRow(
                        icon = Icons.Rounded.Layers,
                        title = "悬浮窗权限",
                        subtitle = if (hasOverlayPermission) "已授予，可在 Moonlight / Steam Link 上层显示" else "未授予，无法显示透明触摸区域",
                        isOk = hasOverlayPermission,
                        actionLabel = if (hasOverlayPermission) null else "前往开启",
                        onAction = { viewModel.openOverlayPermissionSettings(context) },
                    )

                    HorizontalDivider()

                    // 3. Volume Up shortcut (optional)
                    StatusActionRow(
                        icon = Icons.Rounded.AccessibilityNew,
                        title = "音量上键快捷开关（可选）",
                        subtitle = if (accessibilityActive) "无障碍服务已运行，按音量上键可切换触摸区域" else "未开启，可在无障碍设置中启用",
                        isOk = accessibilityActive,
                        actionLabel = if (accessibilityActive) null else "去设置",
                        onAction = { viewModel.openAccessibilitySettings(context) },
                    )
                }
            }
        }

        // Live right stick telemetry
        item {
            ElevatedCard(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = "右摇杆实时监控",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Medium,
                        )
                        Text(
                            text = "显示当前虚拟手柄输出的右摇杆偏转方向与幅度。手指停止滑动或离开屏幕后将自动归零。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = "轴值: (${liveStick.toShortX()}, ${liveStick.toShortY()})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    StickVisualizer(stick = liveStick, size = 112.dp)
                }
            }
        }
    }
}

@Composable
private fun StatusActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String,
    isOk: Boolean,
    actionLabel: String?,
    onAction: () -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = if (isOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(24.dp),
        )
        Column(modifier = Modifier.weight(1f)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(text = title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                Icon(
                    imageVector = if (isOk) Icons.Rounded.CheckCircle else Icons.Rounded.WarningAmber,
                    contentDescription = null,
                    tint = if (isOk) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(16.dp),
                )
            }
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (actionLabel != null) {
            OutlinedButton(
                onClick = onAction,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
            ) {
                Text(actionLabel)
            }
        }
    }
}
