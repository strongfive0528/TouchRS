# TouchRS

**TouchRS** 是一款面向 Android 的原生虚拟右摇杆应用，专为 **Moonlight**、**Steam Link** 等游戏串流客户端及双屏安卓掌机设计，将触摸屏滑动速度（一阶导数）平滑映射为虚拟 Xbox One S 手柄的右摇杆输入。

<img width="2400" height="1080" alt="Screenshot_2026-12-06-09-44-04-750_com peasyo rs" src="https://github.com/user-attachments/assets/edb28e87-70bf-41b6-9ad7-5f1b55fce6be" />
（背景应用： [Peasyo-RS](https://github.com/Geocld/PeaSyo-rs) ），本截图展示了本虚拟触摸板软件在结合Peasyo-RS，串流在PS5上通过原生触摸操作而不是虚拟摇杆游玩「GTA 6」的画面。

## 核心特性

- **Shizuku + `/dev/uinput` 虚拟手柄**
  - 参考 [GKME](https://github.com/4zyz4/GKME) 架构独立实现的轻量级 C/JNI `uinput` 后端，伪装为标准 Xbox One S 手柄（`0x045E:0x02FD`），原生适配 Android 端 Moonlight 与 Steam Link（同时支持 `ABS_Z/ABS_RZ` 与 `ABS_RX/ABS_RY` 轴映射切换）。
- **二维滑动速度映射（一阶导数）**
  - 利用 `MotionEvent` 历史采样计算实时滑动速度（`dp/s`），支持 EMA 平滑、启动速度死区、满偏转速度阈值、灵敏度倍率、线性 / 幂函数（Gamma）/ S 型响应曲线、X/Y 轴反转，以及停顿看门狗与抬手可靠归零。
- **双模式支持**
  - **悬浮窗模式**：严格按归一化选区尺寸创建透明悬浮窗（开启 `FLAG_SPLIT_TOUCH` 支持与底层应用多指并发操作），选区外触摸完全透传；悬浮触摸板默认中性灰，颜色（纯色全色域取色）与透明度完全独立调节。
  - **全屏触摸板模式（双屏掌机）**：无需悬浮窗权限，整屏作为沉浸式右摇杆触摸板，支持自定义背景图片与暗化遮罩，**三指长按退出**。
- **实体手柄融合（可切换）**
  - 在 Shizuku 进程内直接通过 `evdev` 采集实体手柄按键、左摇杆、十字键与扳机并合并输出至虚拟手柄，支持 `EVIOCGRAB` 独占接管防止重复按键，解决部分应用只认单一/最新活跃手柄的问题。
- **截图区域编辑器与多游戏配置**
  - 支持导入游戏截图并拖动/缩放/重新框选归一化矩形区域，自动适配不同分辨率与横竖屏；支持多游戏配置独立保存、复制、重命名与切换。
- **快捷控制 & Material You 界面**
  - 可拖动悬浮球单击暂停/恢复触摸区域、长按返回主界面；可选无障碍服务支持音量上键快捷切换；Material 3 界面支持系统壁纸动态取色与全色域自定义主题色。

## 使用前提

1. Android 8.0（API 26）及以上设备。
2. 安装并启动 [Shizuku](https://shizuku.rikka.app/)（无线调试或 Root 激活均可），并在 TouchRS 中授予 Shizuku 权限。
3. 使用悬浮窗模式时需授予「显示在其他应用上层」权限；使用全屏触摸板模式则无需悬浮窗权限。

## 技术栈

- **Kotlin + Jetpack Compose + Material 3 (Material You)**
- **Shizuku UserService + AIDL + C/JNI (`/dev/uinput` & `evdev`)**
- **WindowManager + ForegroundService + AccessibilityService**

## 本地构建

```powershell
# 配置 local.properties 中的 sdk.dir 后运行
.\gradlew.bat testDebugUnitTest assembleDebug
# Release 构建（在 local.properties 中配置签名属性即可输出签名版 APK）
.\gradlew.bat assembleRelease
```

## 致谢

- 虚拟手柄 `/dev/uinput` 与 Shizuku 架构设计参考了开源项目 [4zyz4/GKME](https://github.com/4zyz4/GKME)。

## 开源协议

本项目基于 [GNU General Public License v3.0 (GPL-3.0)](LICENSE) 开源。
