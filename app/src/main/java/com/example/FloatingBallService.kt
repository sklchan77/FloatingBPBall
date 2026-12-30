package com.example.floatingbpball

import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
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
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator
import kotlin.math.abs

class FloatingBallService : Service() {

    companion object {
        private const val PREFS_NAME = "bob_orb_prefs"
        private const val KEY_POS_X = "pos_x"
        private const val KEY_POS_Y = "pos_y"
        private const val KEY_MODE = "orb_mode"
        private const val AUTO_DIM_DELAY_MS = 15000L
        private const val DIM_ALPHA = 0.70f
    }

    private lateinit var windowManager: WindowManager
    private lateinit var ballView: Ball3DView
    private lateinit var params: WindowManager.LayoutParams
    private lateinit var prefs: SharedPreferences

    private val mainHandler = Handler(Looper.getMainLooper())
    private var snapAnimator: ValueAnimator? = null
    private var sizePx: Int = 0
    private var edgeMarginPx: Int = 0

    private val autoDimRunnable = Runnable {
        if (::ballView.isInitialized && ballView.isAttachedToWindow) {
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
        sizePx = (82 * density).toInt()
        edgeMarginPx = (8 * density).toInt()

        val savedMode = OrbMode.fromName(prefs.getString(KEY_MODE, OrbMode.GLOBE.name))
        ballView = Ball3DView(
            context = this,
            initialMode = savedMode,
            onModeChanged = { newMode ->
                prefs.edit().putString(KEY_MODE, newMode.name).apply()
            },
            onUserActivity = {
                wakeOrbAndScheduleDim()
            }
        )

        val screenW = resources.displayMetrics.widthPixels
        val screenH = resources.displayMetrics.heightPixels
        val defaultX = edgeMarginPx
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
                    if (!isDragging && !longPressHandled) {
                        ballView.onSingleTap(e.rawX, e.rawY)
                    }
                    return true
                }

                override fun onLongPress(e: MotionEvent) {
                    if (!isDragging) {
                        longPressHandled = true
                        ballView.cycleMode()
                    }
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    stopSelf()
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
                    snapAnimator?.cancel()
                    wakeOrbAndScheduleDim()
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    isDragging = false
                    longPressHandled = false
                }
                MotionEvent.ACTION_MOVE -> {
                    if (!longPressHandled) {
                        val dx = (event.rawX - initialTouchX).toInt()
                        val dy = (event.rawY - initialTouchY).toInt()
                        if (abs(dx) > touchSlop || abs(dy) > touchSlop) {
                            isDragging = true
                            val sw = resources.displayMetrics.widthPixels
                            val sh = resources.displayMetrics.heightPixels
                            params.x = (initialX + dx).coerceIn(0, (sw - sizePx).coerceAtLeast(0))
                            params.y = (initialY + dy).coerceIn(0, (sh - sizePx).coerceAtLeast(0))
                            windowManager.updateViewLayout(ballView, params)
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    if (isDragging) {
                        applyMagneticEdgeSnap()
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

    private fun applyMagneticEdgeSnap() {
        val sw = resources.displayMetrics.widthPixels
        val maxX = (sw - sizePx - edgeMarginPx).coerceAtLeast(edgeMarginPx)
        val snapThreshold = (sw * 0.28f).toInt()

        val targetX = when {
            params.x <= snapThreshold -> edgeMarginPx
            params.x + sizePx >= sw - snapThreshold -> maxX
            else -> params.x
        }

        if (targetX == params.x) {
            savePosition(params.x, params.y)
            return
        }

        snapAnimator?.cancel()
        snapAnimator = ValueAnimator.ofInt(params.x, targetX).apply {
            duration = 260L
            interpolator = DecelerateInterpolator(2.2f)
            addUpdateListener { anim ->
                if (ballView.isAttachedToWindow) {
                    params.x = anim.animatedValue as Int
                    windowManager.updateViewLayout(ballView, params)
                }
            }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: android.animation.Animator) {
                    savePosition(params.x, params.y)
                }
            })
            start()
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
        mainHandler.postDelayed(autoDimRunnable, AUTO_DIM_DELAY_MS)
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
            .setContentText("Tap: action • Hold: switch mode • 2× tap: exit")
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
        snapAnimator?.cancel()
        ballView.cleanup()
        if (ballView.isAttachedToWindow) {
            windowManager.removeView(ballView)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
