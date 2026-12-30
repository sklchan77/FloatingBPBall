package com.example.floatingbpball

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import kotlin.math.abs

class FloatingBallService : Service() {

    companion object {
        private const val PREFS_NAME = "bob_orb_prefs"
        private const val KEY_POS_X = "pos_x"
        private const val KEY_POS_Y = "pos_y"
        private const val AUTO_DIM_DELAY_MS = 15000L
        private const val DIM_ALPHA = 0.70f
    }

    private lateinit var windowManager: WindowManager
    private lateinit var ballView: Ball3DView
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var prefs: SharedPreferences
    private var selectorView: ModeSelectorRingView? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var sizePx: Int = 0

    private val autoDimRunnable = Runnable {
        if (selectorView == null && ::ballView.isInitialized && ballView.isAttachedToWindow) {
            ballView.animate().alpha(DIM_ALPHA).setDuration(600L).start()
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate() {
        super.onCreate()
        startMinimalForeground()

        prefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager

        val density = resources.displayMetrics.density
        sizePx = (96 * density).toInt()

        // Always start directly on 3D Earth (Bob) every time the app opens
        ballView = Ball3DView(
            context = this,
            initialMode = OrbMode.GLOBE,
            onUserActivity = { wakeOrbAndScheduleDim() }
        )

        val (screenW, screenH) = getScreenSize()
        val defaultX = (8 * density).toInt()
        val defaultY = (screenH * 0.28f).toInt()
        val savedX = prefs.getInt(KEY_POS_X, defaultX).coerceIn(0, (screenW - sizePx).coerceAtLeast(0))
        val savedY = prefs.getInt(KEY_POS_Y, defaultY).coerceIn(0, (screenH - sizePx).coerceAtLeast(0))

        params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = savedX
            y = savedY
        }

        val touchSlop = ViewConfiguration.get(this).scaledTouchSlop
        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var isDragging = false
        var longPressHandled = false

        val gestureDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    if (!isDragging && !longPressHandled && selectorView == null) {
                        ballView.onSingleTap(e.rawX, e.rawY, e.x, e.y)
                    }
                    return true
                }

                override fun onLongPress(e: MotionEvent) {
                    if (!isDragging && selectorView == null) {
                        longPressHandled = true
                        ballView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        openModeSelectorRing()
                    }
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (selectorView == null) {
                        stopSelf()
                    }
                    return true
                }
            }
        ).apply {
            setIsLongpressEnabled(true)
        }

        ballView.setOnTouchListener { _, event ->
            gestureDetector.onTouchEvent(event)

            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    wakeOrbAndScheduleDim()
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    longPressHandled = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!longPressHandled && selectorView == null) {
                        val dx = (event.rawX - initialTouchX).toInt()
                        val dy = (event.rawY - initialTouchY).toInt()
                        if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                            isDragging = true
                            val (sw, sh) = getScreenSize()
                            params.x = (initialX + dx).coerceIn(0, (sw - sizePx).coerceAtLeast(0))
                            params.y = (initialY + dy).coerceIn(0, (sh - sizePx).coerceAtLeast(0))
                            windowManager.updateViewLayout(ballView, params)
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isDragging) {
                        savePosition(params.x, params.y)
                    }
                    longPressHandled = false
                    wakeOrbAndScheduleDim()
                }
            }
            true
        }

        windowManager.addView(ballView, params)
        wakeOrbAndScheduleDim()
    }

    private fun openModeSelectorRing() {
        if (selectorView != null) return
        mainHandler.removeCallbacks(autoDimRunnable)
        ballView.setPausedForMenu(true)

        val anchorCx = params.x + sizePx * 0.5f
        val anchorCy = params.y + sizePx * 0.5f

        val ring = ModeSelectorRingView(
            context = this,
            currentMode = ballView.currentMode,
            anchorCenterX = anchorCx,
            anchorCenterY = anchorCy,
            onSelectMode = { chosen ->
                dismissModeSelectorRing()
                ballView.setMode(chosen)
                wakeOrbAndScheduleDim()
            },
            onExitApp = {
                dismissModeSelectorRing()
                stopSelf()
            },
            onDismiss = {
                dismissModeSelectorRing()
                ballView.setPausedForMenu(false)
                wakeOrbAndScheduleDim()
            }
        )

        val ringParams = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )

        selectorView = ring
        windowManager.addView(ring, ringParams)
    }

    private fun dismissModeSelectorRing() {
        val ring = selectorView ?: return
        selectorView = null
        try {
            if (ring.isAttachedToWindow) {
                windowManager.removeView(ring)
            }
        } catch (_: Exception) {
        }
    }

    private fun getScreenSize(): Pair<Int, Int> {
        return try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                val bounds = windowManager.maximumWindowMetrics.bounds
                Pair(bounds.width(), bounds.height())
            } else {
                val dm = DisplayMetrics()
                @Suppress("DEPRECATION")
                windowManager.defaultDisplay.getRealMetrics(dm)
                Pair(dm.widthPixels, dm.heightPixels)
            }
        } catch (_: Exception) {
            Pair(resources.displayMetrics.widthPixels, resources.displayMetrics.heightPixels)
        }
    }

    private fun savePosition(x: Int, y: Int) {
        prefs.edit().putInt(KEY_POS_X, x).putInt(KEY_POS_Y, y).apply()
    }

    private fun wakeOrbAndScheduleDim() {
        mainHandler.removeCallbacks(autoDimRunnable)
        if (::ballView.isInitialized && ballView.alpha < 0.99f) {
            ballView.animate().cancel()
            ballView.animate().alpha(1.0f).setDuration(150L).start()
        }
        if (selectorView == null) {
            mainHandler.postDelayed(autoDimRunnable, AUTO_DIM_DELAY_MS)
        }
    }

    private fun startMinimalForeground() {
        val channelId = "bp_orb_channel"
        val manager = getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            channelId,
            "Floating Bob",
            NotificationManager.IMPORTANCE_MIN
        )
        manager.createNotificationChannel(channel)

        val notification = Notification.Builder(this, channelId)
            .setContentTitle("Bob Active")
            .setContentText("Tap: action • Hold: mode ring • 2× tap: exit")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacks(autoDimRunnable)
        dismissModeSelectorRing()
        ballView.cleanup()
        if (ballView.isAttachedToWindow) {
            windowManager.removeView(ballView)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
