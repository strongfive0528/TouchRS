package com.touchrs.app.gamepad

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import com.touchrs.app.model.GamepadAxisMode
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku

sealed class GamepadBackendState(val labelZh: String) {
    data object ShizukuNotInstalled : GamepadBackendState("未安装 Shizuku")
    data object ShizukuNotRunning : GamepadBackendState("Shizuku 未运行")
    data object PermissionRequired : GamepadBackendState("需要 Shizuku 授权")
    data object Binding : GamepadBackendState("正在连接 Shizuku 服务...")
    data object BoundIdle : GamepadBackendState("Shizuku 已就绪 (未创建手柄)")
    data class Ready(val axisMode: GamepadAxisMode) : GamepadBackendState("虚拟手柄运行中 (${axisMode.labelZh})")
    data class Error(val message: String) : GamepadBackendState("异常: $message")
}

interface VirtualGamepadBackend {
    val state: StateFlow<GamepadBackendState>
    val bridgedDeviceName: StateFlow<String?>
    fun refreshState()
    fun requestPermission()
    fun ensureVirtualGamepad(axisMode: GamepadAxisMode): Boolean
    fun setPhysicalBridge(enabled: Boolean, grab: Boolean)
    fun refreshBridgedDeviceName()
    fun setRightStick(rightX: Int, rightY: Int)
    fun zeroRightStick()
    fun releaseVirtualGamepad()
}

/**
 * Shizuku + uinput virtual gamepad backend.
 */
class ShizukuGamepadBackend(context: Context) : VirtualGamepadBackend {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())

    private val _state = MutableStateFlow<GamepadBackendState>(GamepadBackendState.ShizukuNotRunning)
    override val state: StateFlow<GamepadBackendState> = _state.asStateFlow()

    private val _bridgedDeviceName = MutableStateFlow<String?>(null)
    override val bridgedDeviceName: StateFlow<String?> = _bridgedDeviceName.asStateFlow()

    @Volatile
    private var desiredBridgeEnabled = false

    @Volatile
    private var desiredBridgeGrab = true

    @Volatile
    private var binderAlive = false

    @Volatile
    private var service: IVirtualGamepadService? = null

    @Volatile
    private var createdAxisMode: GamepadAxisMode? = null

    @Volatile
    private var desiredAxisMode: GamepadAxisMode? = null

    @Volatile
    private var bindInFlight = false

    private val userServiceArgs = Shizuku.UserServiceArgs(
        ComponentName(appContext.packageName, RemoteGamepadService::class.java.name)
    )
        .daemon(false)
        .processNameSuffix("touchrs_uinput")
        .debuggable(false)
        .version(2)
        .tag(TAG)

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            if (binder == null) return
            bindInFlight = false
            service = IVirtualGamepadService.Stub.asInterface(binder)
            Log.i(TAG, "Shizuku UserService 已连接")
            val pendingMode = desiredAxisMode
            if (pendingMode != null) {
                createDeviceInternal(pendingMode)
            } else {
                _state.value = GamepadBackendState.BoundIdle
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            bindInFlight = false
            service = null
            createdAxisMode = null
            Log.w(TAG, "Shizuku UserService 已断开")
            refreshState()
        }
    }

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        binderAlive = true
        refreshState()
        if (hasShizukuPermission()) {
            bindServiceIfNeeded()
        }
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        binderAlive = false
        bindInFlight = false
        service = null
        createdAxisMode = null
        refreshState()
    }

    private val permissionListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode != REQUEST_CODE_SHIZUKU) return@OnRequestPermissionResultListener
            if (grantResult == PackageManager.PERMISSION_GRANTED) {
                bindServiceIfNeeded()
            }
            refreshState()
        }

    init {
        runCatching {
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionListener)
            binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        }.onFailure {
            Log.e(TAG, "初始化 Shizuku 监听失败", it)
        }
        refreshState()
    }

    fun isShizukuInstalled(): Boolean = try {
        appContext.packageManager.getPackageInfo(SHIZUKU_PACKAGE, 0)
        true
    } catch (_: Exception) {
        false
    }

    fun hasShizukuPermission(): Boolean = try {
        binderAlive && !Shizuku.isPreV11() &&
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
    } catch (_: Throwable) {
        false
    }

    override fun refreshState() {
        binderAlive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        val newState = when {
            !isShizukuInstalled() -> GamepadBackendState.ShizukuNotInstalled
            !binderAlive -> GamepadBackendState.ShizukuNotRunning
            !hasShizukuPermission() -> GamepadBackendState.PermissionRequired
            service == null -> if (bindInFlight) GamepadBackendState.Binding else GamepadBackendState.Binding
            createdAxisMode != null -> GamepadBackendState.Ready(createdAxisMode!!)
            else -> GamepadBackendState.BoundIdle
        }
        _state.value = newState
        if (binderAlive && hasShizukuPermission() && service == null && !bindInFlight) {
            bindServiceIfNeeded()
        }
    }

    override fun requestPermission() {
        mainHandler.post {
            try {
                if (!binderAlive) {
                    refreshState()
                    return@post
                }
                if (Shizuku.isPreV11()) {
                    _state.value = GamepadBackendState.Error("Shizuku 版本过旧，请升级")
                    return@post
                }
                if (hasShizukuPermission()) {
                    bindServiceIfNeeded()
                    refreshState()
                    return@post
                }
                Shizuku.requestPermission(REQUEST_CODE_SHIZUKU)
            } catch (t: Throwable) {
                _state.value = GamepadBackendState.Error("申请授权失败: ${t.message}")
            }
        }
    }

    private fun bindServiceIfNeeded() {
        mainHandler.post {
            if (service != null || bindInFlight) return@post
            if (!binderAlive || !hasShizukuPermission()) return@post
            bindInFlight = true
            _state.value = GamepadBackendState.Binding
            try {
                Shizuku.bindUserService(userServiceArgs, serviceConnection)
            } catch (t: Throwable) {
                bindInFlight = false
                _state.value = GamepadBackendState.Error("绑定用户服务失败: ${t.message}")
                Log.e(TAG, "bindUserService 失败", t)
            }
        }
    }

    override fun ensureVirtualGamepad(axisMode: GamepadAxisMode): Boolean {
        desiredAxisMode = axisMode
        if (!binderAlive || !hasShizukuPermission()) {
            refreshState()
            return false
        }
        val svc = service
        if (svc == null) {
            bindServiceIfNeeded()
            return false
        }
        if (createdAxisMode == axisMode) {
            val alive = runCatching { svc.isCreated }.getOrDefault(false)
            if (alive) {
                _state.value = GamepadBackendState.Ready(axisMode)
                return true
            }
        }
        return createDeviceInternal(axisMode)
    }

    private fun createDeviceInternal(axisMode: GamepadAxisMode): Boolean {
        val svc = service ?: return false
        return try {
            val result = svc.create(axisMode.nativeValue)
            if (result == 0) {
                createdAxisMode = axisMode
                runCatching { svc.setPhysicalBridge(desiredBridgeEnabled, desiredBridgeGrab) }
                _state.value = GamepadBackendState.Ready(axisMode)
                refreshBridgedDeviceName()
                true
            } else {
                createdAxisMode = null
                _state.value = GamepadBackendState.Error("创建 /dev/uinput 失败 (errno=${-result})")
                false
            }
        } catch (t: Throwable) {
            createdAxisMode = null
            _state.value = GamepadBackendState.Error("创建虚拟手柄异常: ${t.message}")
            Log.e(TAG, "createDeviceInternal 异常", t)
            false
        }
    }

    override fun setPhysicalBridge(enabled: Boolean, grab: Boolean) {
        desiredBridgeEnabled = enabled
        desiredBridgeGrab = grab
        val svc = service ?: return
        runCatching {
            svc.setPhysicalBridge(enabled, grab)
        }.onFailure {
            Log.w(TAG, "setPhysicalBridge 失败", it)
        }
        if (!enabled) {
            _bridgedDeviceName.value = null
        } else {
            refreshBridgedDeviceName()
        }
    }

    override fun refreshBridgedDeviceName() {
        val svc = service
        if (svc == null || createdAxisMode == null || !desiredBridgeEnabled) {
            _bridgedDeviceName.value = null
            return
        }
        val name = runCatching { svc.bridgedDeviceName }.getOrNull()?.takeIf { it.isNotBlank() }
        _bridgedDeviceName.value = name
    }

    override fun setRightStick(rightX: Int, rightY: Int) {
        val svc = service ?: return
        if (createdAxisMode == null) return
        try {
            svc.setRightStick(rightX, rightY)
        } catch (t: Throwable) {
            Log.w(TAG, "setRightStick 失败", t)
        }
    }

    override fun zeroRightStick() {
        setRightStick(0, 0)
    }

    override fun releaseVirtualGamepad() {
        desiredAxisMode = null
        val svc = service
        createdAxisMode = null
        _bridgedDeviceName.value = null
        if (svc != null) {
            runCatching {
                svc.setRightStick(0, 0)
                svc.release()
            }
        }
        refreshState()
    }

    fun openShizukuApp(context: Context) {
        val launch = context.packageManager.getLaunchIntentForPackage(SHIZUKU_PACKAGE)
        if (launch != null) {
            launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            context.startActivity(launch)
        } else {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(SHIZUKU_DOWNLOAD_URL))
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { context.startActivity(intent) }
        }
    }

    companion object {
        private const val TAG = "TouchRS_ShizukuBackend"
        private const val REQUEST_CODE_SHIZUKU = 0x5452
        const val SHIZUKU_PACKAGE = "moe.shizuku.privileged.api"
        const val SHIZUKU_DOWNLOAD_URL = "https://shizuku.rikka.app/download/"
    }
}
