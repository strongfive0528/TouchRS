package com.touchrs.app.overlay

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import android.provider.Settings
import android.util.DisplayMetrics
import android.util.Log
import android.view.Gravity
import android.view.WindowManager
import androidx.core.app.NotificationCompat
import com.touchrs.app.MainActivity
import com.touchrs.app.R
import com.touchrs.app.TouchRsApp
import com.touchrs.app.input.StickOutput
import com.touchrs.app.model.GameProfile
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Foreground service hosting the WindowManager touch capture area and draggable floating ball,
 * bridging velocity-mapped stick output to the Shizuku uinput virtual gamepad backend.
 */
class TouchOverlayService : Service() {

    private lateinit var windowManager: WindowManager
    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    private var touchPadView: TouchPadOverlayView? = null
    private var touchPadLayoutParams: WindowManager.LayoutParams? = null
    private var touchPadAttached = false

    private var ballView: FloatingBallView? = null
    private var ballLayoutParams: WindowManager.LayoutParams? = null

    private var touchPadEnabled = true
    private var currentProfile: GameProfile? = null

    override fun onCreate() {
        super.onCreate()
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        createNotificationChannel()

        val app = TouchRsApp.instance
        currentProfile = app.profileRepository.activeProfile.value

        startForeground(NOTIFICATION_ID, buildNotification())
        OverlayRuntimeState.setServiceRunning(true)
        OverlayRuntimeState.setTouchPadEnabled(true)

        if (Settings.canDrawOverlays(this)) {
            setupOverlays()
        } else {
            Log.w(TAG, "未授予悬浮窗权限，停止服务")
            stopSelf()
            return
        }

        // Ensure virtual gamepad is created with active profile's axis mode & physical bridge settings
        val initSettings = app.profileRepository.settings.value
        app.gamepadBackend.setPhysicalBridge(
            initSettings.mergePhysicalGamepad,
            initSettings.grabPhysicalGamepad,
        )
        app.gamepadBackend.ensureVirtualGamepad(app.profileRepository.activeProfile.value.params.axisMode)

        // React to live profile & parameter changes
        serviceScope.launch {
            app.profileRepository.activeProfile.collectLatest { profile ->
                val axisChanged = currentProfile?.params?.axisMode != profile.params.axisMode
                currentProfile = profile
                touchPadView?.updateParams(profile.params)
                updateTouchPadBounds()
                if (axisChanged) {
                    app.gamepadBackend.ensureVirtualGamepad(profile.params.axisMode)
                }
                updateNotification()
            }
        }

        // React to live physical gamepad merge toggle changes
        serviceScope.launch {
            app.profileRepository.settings.collectLatest { settings ->
                app.gamepadBackend.setPhysicalBridge(
                    settings.mergePhysicalGamepad,
                    settings.grabPhysicalGamepad,
                )
            }
        }

        // Periodically refresh bridged physical gamepad name when enabled
        serviceScope.launch {
            while (isActive) {
                if (app.profileRepository.settings.value.mergePhysicalGamepad) {
                    app.gamepadBackend.refreshBridgedDeviceName()
                }
                delay(1500L)
            }
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopSelf()
                return START_NOT_STICKY
            }

            ACTION_TOGGLE_TOUCHPAD -> {
                setTouchPadEnabled(!touchPadEnabled)
            }

            ACTION_SET_TOUCHPAD_ENABLED -> {
                val enabled = intent.getBooleanExtra(EXTRA_ENABLED, true)
                setTouchPadEnabled(enabled)
            }

            ACTION_REFRESH -> {
                updateTouchPadBounds()
                currentProfile?.let {
                    TouchRsApp.instance.gamepadBackend.ensureVirtualGamepad(it.params.axisMode)
                }
            }
        }
        return START_STICKY
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        updateTouchPadBounds()
        clampFloatingBallToScreen()
    }

    override fun onDestroy() {
        serviceScope.cancel()
        removeOverlays()
        TouchRsApp.instance.gamepadBackend.zeroRightStick()
        TouchRsApp.instance.gamepadBackend.releaseVirtualGamepad()
        OverlayRuntimeState.setServiceRunning(false)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private fun setupOverlays() {
        val profile = currentProfile ?: TouchRsApp.instance.profileRepository.activeProfile.value
        val (screenW, screenH) = currentScreenSize()

        // 1. Touch capture overlay sized strictly to the profile's normalized rectangle
        val rect = profile.region.toPixelRect(screenW, screenH)
        val padView = TouchPadOverlayView(this, profile.params) { output ->
            handleStickOutput(output)
        }
        val padParams = WindowManager.LayoutParams(
            rect.width().coerceAtLeast(16),
            rect.height().coerceAtLeast(16),
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_SPLIT_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = rect.left
            y = rect.top
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
            }
        }

        touchPadView = padView
        touchPadLayoutParams = padParams
        if (touchPadEnabled) {
            runCatching {
                windowManager.addView(padView, padParams)
                touchPadAttached = true
            }.onFailure {
                Log.e(TAG, "添加触摸区域悬浮窗失败", it)
            }
        }

        // 2. Draggable floating control ball
        val settings = TouchRsApp.instance.profileRepository.settings.value
        val ballSizePx = (FloatingBallView.BALL_SIZE_DP * resources.displayMetrics.density).toInt()
        val initialBallX = ((settings.floatingBallNormX * screenW).toInt() - ballSizePx / 2)
            .coerceIn(0, (screenW - ballSizePx).coerceAtLeast(0))
        val initialBallY = ((settings.floatingBallNormY * screenH).toInt() - ballSizePx / 2)
            .coerceIn(0, (screenH - ballSizePx).coerceAtLeast(0))

        val ball = FloatingBallView(
            context = this,
            onToggle = { setTouchPadEnabled(!touchPadEnabled) },
            onLongPress = { openMainActivity() },
            onMoveBy = { dx, dy -> moveFloatingBall(dx, dy) },
            onDragEnd = { persistFloatingBallPosition() },
        ).apply {
            setTouchPadActive(touchPadEnabled)
            alpha = 0.88f
        }

        val bParams = WindowManager.LayoutParams(
            ballSizePx,
            ballSizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_SPLIT_TOUCH or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT,
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = initialBallX
            y = initialBallY
        }

        ballView = ball
        ballLayoutParams = bParams
        runCatching {
            windowManager.addView(ball, bParams)
        }.onFailure {
            Log.e(TAG, "添加悬浮球失败", it)
        }
    }

    private fun setTouchPadEnabled(enabled: Boolean) {
        if (touchPadEnabled == enabled) return
        touchPadEnabled = enabled
        OverlayRuntimeState.setTouchPadEnabled(enabled)
        ballView?.setTouchPadActive(enabled)

        val padView = touchPadView
        val padParams = touchPadLayoutParams
        if (padView != null && padParams != null) {
            if (enabled) {
                if (!touchPadAttached) {
                    updateTouchPadBounds()
                    runCatching {
                        windowManager.addView(padView, padParams)
                        touchPadAttached = true
                    }
                }
            } else {
                padView.forceZero()
                TouchRsApp.instance.gamepadBackend.zeroRightStick()
                if (touchPadAttached) {
                    runCatching {
                        windowManager.removeView(padView)
                        touchPadAttached = false
                    }
                }
            }
        }

        performToggleHaptic()
        updateNotification()
    }

    private fun handleStickOutput(output: StickOutput) {
        OverlayRuntimeState.updateLiveStick(output)
        TouchRsApp.instance.gamepadBackend.setRightStick(output.toShortX(), output.toShortY())
    }

    private fun updateTouchPadBounds() {
        val profile = currentProfile ?: return
        val padView = touchPadView ?: return
        val padParams = touchPadLayoutParams ?: return
        val (screenW, screenH) = currentScreenSize()
        val rect = profile.region.toPixelRect(screenW, screenH)
        padParams.x = rect.left
        padParams.y = rect.top
        padParams.width = rect.width().coerceAtLeast(16)
        padParams.height = rect.height().coerceAtLeast(16)
        if (touchPadAttached) {
            runCatching { windowManager.updateViewLayout(padView, padParams) }
        }
    }

    private fun moveFloatingBall(dx: Int, dy: Int) {
        val ball = ballView ?: return
        val params = ballLayoutParams ?: return
        val (screenW, screenH) = currentScreenSize()
        params.x = (params.x + dx).coerceIn(0, (screenW - params.width).coerceAtLeast(0))
        params.y = (params.y + dy).coerceIn(0, (screenH - params.height).coerceAtLeast(0))
        runCatching { windowManager.updateViewLayout(ball, params) }
    }

    private fun clampFloatingBallToScreen() {
        moveFloatingBall(0, 0)
    }

    private fun persistFloatingBallPosition() {
        val params = ballLayoutParams ?: return
        val (screenW, screenH) = currentScreenSize()
        if (screenW <= 0 || screenH <= 0) return
        val normX = ((params.x + params.width / 2f) / screenW).coerceIn(0.02f, 0.98f)
        val normY = ((params.y + params.height / 2f) / screenH).coerceIn(0.02f, 0.98f)
        TouchRsApp.instance.profileRepository.updateSettings {
            it.copy(floatingBallNormX = normX, floatingBallNormY = normY)
        }
    }

    private fun removeOverlays() {
        touchPadView?.let { pad ->
            pad.forceZero()
            if (touchPadAttached) {
                runCatching { windowManager.removeView(pad) }
                touchPadAttached = false
            }
        }
        touchPadView = null
        touchPadLayoutParams = null

        ballView?.let { ball ->
            runCatching { windowManager.removeView(ball) }
        }
        ballView = null
        ballLayoutParams = null
    }

    private fun openMainActivity() {
        val intent = Intent(this, MainActivity::class.java).apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        }
        startActivity(intent)
    }

    private fun performToggleHaptic() {
        if (!TouchRsApp.instance.profileRepository.settings.value.hapticFeedbackEnabled) return
        runCatching {
            val vibrator = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                (getSystemService(VIBRATOR_MANAGER_SERVICE) as VibratorManager).defaultVibrator
            } else {
                @Suppress("DEPRECATION")
                getSystemService(VIBRATOR_SERVICE) as Vibrator
            }
            vibrator.vibrate(VibrationEffect.createOneShot(20L, VibrationEffect.DEFAULT_AMPLITUDE))
        }
    }

    private fun currentScreenSize(): Pair<Int, Int> {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            val bounds = windowManager.currentWindowMetrics.bounds
            bounds.width() to bounds.height()
        } else {
            val dm = DisplayMetrics()
            @Suppress("DEPRECATION")
            windowManager.defaultDisplay.getRealMetrics(dm)
            dm.widthPixels to dm.heightPixels
        }
    }

    private fun createNotificationChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "TouchRS 悬浮窗服务",
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = "保持虚拟右摇杆触摸区域在后台运行"
        }
        nm.createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openIntent = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val toggleIntent = PendingIntent.getService(
            this,
            1,
            Intent(this, TouchOverlayService::class.java).apply { action = ACTION_TOGGLE_TOUCHPAD },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        val stopIntent = PendingIntent.getService(
            this,
            2,
            Intent(this, TouchOverlayService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        val profileName = currentProfile?.name ?: "默认右摇杆"
        val statusLabel = if (touchPadEnabled) "触摸区域已启用" else "触摸区域已暂停"

        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle("TouchRS · $profileName")
            .setContentText(statusLabel)
            .setOngoing(true)
            .setContentIntent(openIntent)
            .addAction(0, if (touchPadEnabled) "暂停" else "启用", toggleIntent)
            .addAction(0, "停止服务", stopIntent)
            .build()
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(NOTIFICATION_ID, buildNotification())
    }

    companion object {
        private const val TAG = "TouchRS_OverlaySvc"
        private const val CHANNEL_ID = "touchrs_overlay_channel"
        private const val NOTIFICATION_ID = 1001

        const val ACTION_START = "com.touchrs.app.action.START"
        const val ACTION_STOP = "com.touchrs.app.action.STOP"
        const val ACTION_TOGGLE_TOUCHPAD = "com.touchrs.app.action.TOGGLE_TOUCHPAD"
        const val ACTION_SET_TOUCHPAD_ENABLED = "com.touchrs.app.action.SET_TOUCHPAD_ENABLED"
        const val ACTION_REFRESH = "com.touchrs.app.action.REFRESH"
        const val EXTRA_ENABLED = "extra_enabled"

        fun start(context: Context) {
            val intent = Intent(context, TouchOverlayService::class.java).apply {
                action = ACTION_START
            }
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            val intent = Intent(context, TouchOverlayService::class.java).apply {
                action = ACTION_STOP
            }
            context.startService(intent)
        }

        fun toggleTouchPad(context: Context) {
            if (!OverlayRuntimeState.serviceRunning.value) return
            val intent = Intent(context, TouchOverlayService::class.java).apply {
                action = ACTION_TOGGLE_TOUCHPAD
            }
            context.startService(intent)
        }
    }
}
