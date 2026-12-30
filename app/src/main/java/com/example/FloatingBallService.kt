package com.example.floatingbpball

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.PixelFormat
import android.os.Build
import android.os.IBinder
import android.view.GestureDetector
import android.view.Gravity
import android.view.MotionEvent
import android.view.ViewConfiguration
import android.view.WindowManager
import kotlin.math.abs

class FloatingBallService : Service() {

    private lateinit var windowManager: WindowManager
    private lateinit var ballView: Ball3DView
    private lateinit var params: WindowManager.LayoutParams

    @SuppressLint("ClickableViewAccessibility")
    override fun onCreate() {
        super.onCreate()
        startMinimalForeground()

        windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
        ballView = Ball3DView(this)

        // 78dp floating orb size (compact, crisp detail for Clock & 3D Earth)
        val sizePx = (78 * resources.displayMetrics.density).toInt()

        params = WindowManager.LayoutParams(
            sizePx,
            sizePx,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 60
            y = 300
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
                        ballView.cycleMode() // Cycle indefinitely: BP -> Clock -> Globe -> BP
                    }
                }

                override fun onDoubleTap(e: MotionEvent): Boolean {
                    stopSelf() // Exit app cleanly on double touch in any mode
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
                            params.x = initialX + dx
                            params.y = initialY + dy
                            windowManager.updateViewLayout(ballView, params)
                        }
                    }
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    longPressHandled = false
                }
            }
            true
        }

        windowManager.addView(ballView, params)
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
            .setContentText("Tap: spin • Hold: switch mode • 2× tap: exit")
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
        ballView.cleanup()
        if (ballView.isAttachedToWindow) {
            windowManager.removeView(ballView)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
