package com.touchrs.app.gamepad

import android.content.Context
import android.os.Process
import android.util.Log
import java.util.concurrent.atomic.AtomicInteger

/**
 * Runs inside the Shizuku UserService process (shell/root) to manage /dev/uinput
 * and optional physical gamepad evdev bridging.
 */
class RemoteGamepadService @JvmOverloads constructor(
    @Suppress("unused") private val context: Context? = null,
) : IVirtualGamepadService.Stub() {

    private val fd = AtomicInteger(-1)
    private val lock = Any()
    private var currentAxisMode = -1

    @Volatile
    private var bridgeEnabled = false

    @Volatile
    private var bridgeGrab = true

    override fun create(axisMode: Int): Int {
        if (!NativeUinputDevice.isLoaded()) {
            Log.e(TAG, "libtouchrs_uinput 加载失败: ${NativeUinputDevice.getLoadError()}")
            return -19 // -ENODEV
        }
        synchronized(lock) {
            val existing = fd.get()
            if (existing >= 0) {
                if (currentAxisMode == axisMode) {
                    NativeUinputDevice.nativeSetPhysicalBridge(
                        existing,
                        if (bridgeEnabled) 1 else 0,
                        if (bridgeGrab) 1 else 0,
                    )
                    return 0
                }
                NativeUinputDevice.nativeDestroy(existing)
                fd.set(-1)
            }
            val newFd = NativeUinputDevice.nativeCreate(axisMode)
            if (newFd < 0) {
                Log.e(TAG, "创建 uinput 虚拟手柄失败 errno=${-newFd}")
                return newFd
            }
            fd.set(newFd)
            currentAxisMode = axisMode
            NativeUinputDevice.nativeSetPhysicalBridge(
                newFd,
                if (bridgeEnabled) 1 else 0,
                if (bridgeGrab) 1 else 0,
            )
            Log.i(TAG, "虚拟手柄创建成功 fd=$newFd axisMode=$axisMode bridge=$bridgeEnabled grab=$bridgeGrab")
            return 0
        }
    }

    override fun setRightStick(rightX: Int, rightY: Int) {
        val currentFd = fd.get()
        if (currentFd < 0 || !NativeUinputDevice.isLoaded()) return
        NativeUinputDevice.nativeSetRightStick(currentFd, rightX, rightY)
    }

    override fun setPhysicalBridge(enabled: Boolean, grab: Boolean) {
        bridgeEnabled = enabled
        bridgeGrab = grab
        val currentFd = fd.get()
        if (currentFd >= 0 && NativeUinputDevice.isLoaded()) {
            NativeUinputDevice.nativeSetPhysicalBridge(
                currentFd,
                if (enabled) 1 else 0,
                if (grab) 1 else 0,
            )
            Log.i(TAG, "实体手柄融合状态更新: enabled=$enabled grab=$grab")
        }
    }

    override fun getBridgedDeviceName(): String {
        val currentFd = fd.get()
        if (currentFd < 0 || !NativeUinputDevice.isLoaded()) return ""
        return NativeUinputDevice.nativeGetBridgedDeviceName(currentFd) ?: ""
    }

    override fun release() {
        synchronized(lock) {
            val currentFd = fd.getAndSet(-1)
            currentAxisMode = -1
            if (currentFd >= 0 && NativeUinputDevice.isLoaded()) {
                NativeUinputDevice.nativeDestroy(currentFd)
                Log.i(TAG, "虚拟手柄已释放 fd=$currentFd")
            }
        }
    }

    override fun isCreated(): Boolean = fd.get() >= 0

    override fun exitService() {
        release()
        Process.killProcess(Process.myPid())
    }

    companion object {
        private const val TAG = "TouchRS_RemoteGamepad"
    }
}
