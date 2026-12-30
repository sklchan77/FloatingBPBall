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
import android.view.ScaleGestureDetector
import android.view.ViewConfiguration
import android.view.WindowManager
import kotlin.math.abs
import kotlin.math.min
import kotlin.math.roundToInt

class FloatingBallService : Service() {

    companion object {
        private const val PREFS_NAME = "bob_orb_prefs"
        private const val KEY_POS_X = "pos_x"
        private const val KEY_POS_Y = "pos_y"
        private const val KEY_SCALE = "orb_scale"
        private const val BASE_SIZE_DP = 96f
        private const val MIN_SCALE = 0.50f
        private const val MAX_SCALE = 4.00f
        private const val AUTO_DIM_DELAY_MS = 15000L
        private const val DIM_ALPHA = 0.70f
    }

    private lateinit var windowManager: WindowManager
    private lateinit var ballView: Ball3DView
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var prefs: SharedPreferences
    private var selectorView: ModeSelectorRingView? = null

    private val mainHandler = Handler(Looper.getMainLooper())
    private var currentScale: Float = 1.0f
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

        // Restore saved scale (50%..400%) & exact saved (x, y) position across restarts
        currentScale = prefs.getFloat(KEY_SCALE, 1.0f).coerceIn(MIN_SCALE, MAX_SCALE)
        sizePx = computeSizePx(currentScale)

        // Always start directly on 3D Earth (Bob) every time the app opens
        ballView = Ball3DView(
            context = this,
            initialMode = OrbMode.GLOBE,
            onUserActivity = { wakeOrbAndScheduleDim() }
        )

        val density = resources.displayMetrics.density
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
        var isPinching = false

        // Direct two-finger pinch-to-zoom anywhere on Bob (50%..400%)
        val scaleDetector = ScaleGestureDetector(
            this,
            object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
                override fun onScaleBegin(detector: ScaleGestureDetector): Boolean {
                    isPinching = true
                    isDragging = false
                    return true
                }

                override fun onScale(detector: ScaleGestureDetector): Boolean {
                    val nextScale = (currentScale * detector.scaleFactor).coerceIn(MIN_SCALE, MAX_SCALE)
                    applyScale(nextScale, persist = false, showBadge = true)
                    return true
                }

                override fun onScaleEnd(detector: ScaleGestureDetector) {
                    saveState(params.x, params.y, currentScale)
                }
            }
        )

        val gestureDetector = GestureDetector(
            this,
            object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(e: MotionEvent): Boolean = true

                override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                    if (!isDragging && !longPressHandled && !isPinching && selectorView == null) {
                        ballView.onSingleTap(e.rawX, e.rawY, e.x, e.y)
                    }
                    return true
                }

                override fun onLongPress(e: MotionEvent) {
                    if (!isDragging && !isPinching && selectorView == null) {
                        longPressHandled = true
                        ballView.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                        openModeSelectorRing()
                    }
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    if (!isPinching && selectorView == null) {
                        stopSelf()
                    }
                    return true
                }
            }
        ).apply {
            setIsLongpressEnabled(true)
        }

        ballView.setOnTouchListener { _, event ->
            scaleDetector.onTouchEvent(event)
            if (!isPinching) {
                gestureDetector.onTouchEvent(event)
            }

            when (event.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    wakeOrbAndScheduleDim()
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    longPressHandled = false
                    isPinching = false
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    isPinching = true
                    isDragging = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!longPressHandled && !isPinching && event.pointerCount == 1 && selectorView == null) {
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
                    if (isDragging || isPinching) {
                        saveState(params.x, params.y, currentScale)
                    }
                    isDragging = false
                    isPinching = false
                    longPressHandled = false
                    wakeOrbAndScheduleDim()
                }
            }
            true
        }

        windowManager.addView(ballView, params)
        wakeOrbAndScheduleDim()
    }

    private fun computeSizePx(scale: Float): Int {
        val density = resources.displayMetrics.density
        val desired = (BASE_SIZE_DP * density * scale).roundToInt()
        val (sw, sh) = getScreenSize()
        val maxAllowed = min(sw, sh).coerceAtLeast((BASE_SIZE_DP * density).roundToInt())
        return desired.coerceIn((BASE_SIZE_DP * density * MIN_SCALE).roundToInt(), maxAllowed)
    }

    /**
     * Smoothly resizes Bob around its current visual center, clamping cleanly within display bounds
     * and persisting both scale and updated (x, y) coordinates.
     */
    private fun applyScale(newScale: Float, persist: Boolean, showBadge: Boolean) {
        val clamped = newScale.coerceIn(MIN_SCALE, MAX_SCALE)
        val newSizePx = computeSizePx(clamped)
        currentScale = clamped

        if (newSizePx != sizePx && ballView.isAttachedToWindow) {
            val centerX = params.x + sizePx * 0.5f
            val centerY = params.y + sizePx * 0.5f
            sizePx = newSizePx

            val (sw, sh) = getScreenSize()
            params.width = sizePx
            params.height = sizePx
            params.x = (centerX - sizePx * 0.5f).roundToInt().coerceIn(0, (sw - sizePx).coerceAtLeast(0))
            params.y = (centerY - sizePx * 0.5f).roundToInt().coerceIn(0, (sh - sizePx).coerceAtLeast(0))
            windowManager.updateViewLayout(ballView, params)
        }

        if (showBadge) {
            ballView.showTransientBadge("${(currentScale * 100f).roundToInt()}%")
        }
        if (persist) {
            saveState(params.x, params.y, currentScale)
        }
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
            initialScale = currentScale,
            anchorCenterX = anchorCx,
            anchorCenterY = anchorCy,
            onSelectMode = { chosen ->
                dismissModeSelectorRing()
                ballView.setMode(chosen)
                wakeOrbAndScheduleDim()
            },
            onScaleChanged = { newScale ->
                applyScale(newScale, persist = true, showBadge = false)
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

    private fun saveState(x: Int, y: Int, scale: Float) {
        prefs.edit()
            .putInt(KEY_POS_X, x)
            .putInt(KEY_POS_Y, y)
            .putFloat(KEY_SCALE, scale)
            .apply()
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
            .setContentText("Tap: action • Hold: modes & size • Pinch: zoom • 2× tap: exit")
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
