package com.tom2048.auto

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.graphics.Rect
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.TextView
import kotlin.math.max
import kotlin.math.roundToInt

class OverlayManager(
    private val context: Context,
    private val onTogglePlay: (Boolean) -> Unit,
    private val onClose: () -> Unit
) {
    private val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
    private val prefs = context.getSharedPreferences("tom2048_prefs", Context.MODE_PRIVATE)

    private var controlsView: View? = null
    private var controlsParams: WindowManager.LayoutParams? = null
    private var calibContainer: FrameLayout? = null

    private var btnPlay: Button? = null
    private var tvInfo: TextView? = null
    private var isPlaying = false

    fun showControls() {
        if (controlsView != null) return

        val view = LayoutInflater.from(context).inflate(R.layout.overlay_controls, null)
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 40
            y = 140
        }

        btnPlay = view.findViewById(R.id.btnTogglePlay)
        tvInfo = view.findViewById(R.id.tvOverlayInfo)
        val btnCalibrate = view.findViewById<Button>(R.id.btnCalibrate)
        val btnClose = view.findViewById<Button>(R.id.btnCloseOverlay)
        val dragHandle = view.findViewById<TextView>(R.id.tvDragHandle)

        btnPlay?.setOnClickListener {
            setPlaying(!isPlaying)
            onTogglePlay(isPlaying)
        }

        btnCalibrate.setOnClickListener {
            if (isPlaying) {
                setPlaying(false)
                onTogglePlay(false)
            }
            toggleCalibration()
        }

        btnClose.setOnClickListener {
            setPlaying(false)
            onTogglePlay(false)
            hideCalibration()
            onClose()
        }

        setupDrag(dragHandle, params, view)

        wm.addView(view, params)
        controlsView = view
        controlsParams = params
    }

    fun setPlaying(playing: Boolean) {
        isPlaying = playing
        btnPlay?.post {
            btnPlay?.text = if (playing) "Dừng" else "Chạy"
            btnPlay?.backgroundTintList = android.content.res.ColorStateList.valueOf(
                Color.parseColor(if (playing) "#EF4444" else "#10B981")
            )
        }
    }

    fun updateInfo(text: String) {
        tvInfo?.post { tvInfo?.text = text }
    }

    fun getGridRect(): Rect {
        val dm = context.resources.displayMetrics
        val defaultSize = (dm.widthPixels * 0.84f).roundToInt()
        val defaultLeft = (dm.widthPixels - defaultSize) / 2
        val defaultTop = (dm.heightPixels - defaultSize) / 2

        val left = prefs.getInt("grid_left", defaultLeft)
        val top = prefs.getInt("grid_top", defaultTop)
        val right = prefs.getInt("grid_right", defaultLeft + defaultSize)
        val bottom = prefs.getInt("grid_bottom", defaultTop + defaultSize)
        return Rect(left, top, right, bottom)
    }

    private fun saveGridRect(rect: Rect) {
        prefs.edit()
            .putInt("grid_left", rect.left)
            .putInt("grid_top", rect.top)
            .putInt("grid_right", rect.right)
            .putInt("grid_bottom", rect.bottom)
            .apply()
    }

    private fun toggleCalibration() {
        if (calibContainer != null) {
            hideCalibration()
            return
        }
        val rect = getGridRect()
        val calibView = GridCalibrationView(context, rect)

        val saveBtn = Button(context).apply {
            text = "Lưu khung 4x4"
            setBackgroundColor(Color.parseColor("#10B981"))
            setTextColor(Color.WHITE)
            setOnClickListener {
                saveGridRect(calibView.gridRect)
                updateInfo("Đã lưu khung (${calibView.gridRect.width()}x${calibView.gridRect.height()})")
                hideCalibration()
            }
        }

        val container = FrameLayout(context).apply {
            addView(
                calibView,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT,
                    FrameLayout.LayoutParams.MATCH_PARENT
                )
            )
            addView(
                saveBtn,
                FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    FrameLayout.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL
                ).apply { bottomMargin = 80 }
            )
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        )

        wm.addView(container, params)
        calibContainer = container
    }

    private fun hideCalibration() {
        calibContainer?.let {
            runCatching { wm.removeView(it) }
        }
        calibContainer = null
    }

    fun destroy() {
        hideCalibration()
        controlsView?.let {
            runCatching { wm.removeView(it) }
        }
        controlsView = null
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun setupDrag(handle: View, params: WindowManager.LayoutParams, root: View) {
        var initX = 0
        var initY = 0
        var touchX = 0f
        var touchY = 0f

        handle.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initX = params.x
                    initY = params.y
                    touchX = event.rawX
                    touchY = event.rawY
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    params.x = initX + (event.rawX - touchX).roundToInt()
                    params.y = initY + (event.rawY - touchY).roundToInt()
                    wm.updateViewLayout(root, params)
                    true
                }
                else -> false
            }
        }
    }

    private class GridCalibrationView(
        context: Context,
        initialRect: Rect
    ) : View(context) {

        val gridRect = Rect(initialRect)

        private val bgPaint = Paint().apply {
            color = Color.argb(90, 0, 0, 0)
        }
        private val borderPaint = Paint().apply {
            color = Color.parseColor("#38BDF8")
            style = Paint.Style.STROKE
            strokeWidth = 6f
        }
        private val linePaint = Paint().apply {
            color = Color.argb(180, 56, 189, 248)
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
        }
        private val handlePaint = Paint().apply {
            color = Color.parseColor("#F59E0B")
            style = Paint.Style.FILL
        }

        private var mode = 0 // 1 = drag, 2 = resize bottom-right
        private var lastX = 0f
        private var lastY = 0f

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            canvas.drawRect(0f, 0f, width.toFloat(), height.toFloat(), bgPaint)
            canvas.drawRect(gridRect, borderPaint)

            val cellW = gridRect.width() / 4f
            val cellH = gridRect.height() / 4f
            for (i in 1..3) {
                val x = gridRect.left + cellW * i
                val y = gridRect.top + cellH * i
                canvas.drawLine(x, gridRect.top.toFloat(), x, gridRect.bottom.toFloat(), linePaint)
                canvas.drawLine(gridRect.left.toFloat(), y, gridRect.right.toFloat(), y, linePaint)
            }

            // Bottom-right resize handle
            canvas.drawCircle(
                gridRect.right.toFloat(),
                gridRect.bottom.toFloat(),
                28f,
                handlePaint
            )
        }

        @SuppressLint("ClickableViewAccessibility")
        override fun onTouchEvent(event: MotionEvent): Boolean {
            val x = event.rawX
            val y = event.rawY
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    val nearCorner = kotlin.math.abs(x - gridRect.right) < 70 &&
                        kotlin.math.abs(y - gridRect.bottom) < 70
                    mode = when {
                        nearCorner -> 2
                        gridRect.contains(x.toInt(), y.toInt()) -> 1
                        else -> 0
                    }
                    lastX = x
                    lastY = y
                    return mode != 0
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (x - lastX).roundToInt()
                    val dy = (y - lastY).roundToInt()
                    if (mode == 1) {
                        gridRect.offset(dx, dy)
                    } else if (mode == 2) {
                        val size = max(240, max(gridRect.width() + dx, gridRect.height() + dy))
                        gridRect.right = gridRect.left + size
                        gridRect.bottom = gridRect.top + size
                    }
                    lastX = x
                    lastY = y
                    invalidate()
                    return mode != 0
                }
                MotionEvent.ACTION_UP -> {
                    mode = 0
                    return true
                }
            }
            return super.onTouchEvent(event)
        }
    }
}
