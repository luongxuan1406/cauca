package com.tom2048.auto

import android.app.Activity
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

class AutoPlayService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var playJob: Job? = null

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null

    private lateinit var overlayManager: OverlayManager
    private lateinit var recognizer: BoardRecognizer

    private var screenW = 0
    private var screenH = 0
    private var screenDpi = 0

    override fun onCreate() {
        super.onCreate()
        recognizer = BoardRecognizer()
        overlayManager = OverlayManager(
            context = this,
            onTogglePlay = { running ->
                if (running) startLoop() else stopLoop()
            },
            onClose = {
                stopSelf()
            }
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNotification()

        val resultCode = intent?.getIntExtra(EXTRA_RESULT_CODE, Activity.RESULT_CANCELED)
            ?: Activity.RESULT_CANCELED
        val data = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra(EXTRA_RESULT_DATA, Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra(EXTRA_RESULT_DATA)
        }

        if (resultCode == Activity.RESULT_OK && data != null && mediaProjection == null) {
            val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            mediaProjection = mgr.getMediaProjection(resultCode, data)
            setupVirtualDisplay()
            overlayManager.showControls()
        }

        return START_NOT_STICKY
    }

    private fun startForegroundNotification() {
        val channelId = "tom2048_auto_channel"
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        val channel = NotificationChannel(
            channelId,
            "Tom 2048 Auto",
            NotificationManager.IMPORTANCE_LOW
        )
        nm.createNotificationChannel(channel)

        val notification: Notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle("Tom 2048 Auto đang chạy")
            .setContentText("Sử dụng thanh điều khiển nổi để căn khung và bật auto.")
            .setSmallIcon(android.R.drawable.ic_media_play)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(
                1001,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
            )
        } else {
            startForeground(1001, notification)
        }
    }

    private fun setupVirtualDisplay() {
        val dm = resources.displayMetrics
        screenW = dm.widthPixels
        screenH = dm.heightPixels
        screenDpi = dm.densityDpi

        imageReader = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 2)
        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "Tom2048Capture",
            screenW,
            screenH,
            screenDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface,
            null,
            null
        )
    }

    private fun startLoop() {
        if (playJob?.isActive == true) return
        val acc = SwipeAccessibilityService.instance
        if (acc == null) {
            overlayManager.setPlaying(false)
            overlayManager.updateInfo("Lỗi: Chưa bật quyền Trợ năng!")
            return
        }

        playJob = scope.launch {
            var prevGrid: IntArray? = null
            var lastMove: Direction? = null
            var excludedMove: Direction? = null
            var stuckCount = 0

            while (isActive) {
                val frame = captureBitmap()
                if (frame == null) {
                    delay(120)
                    continue
                }

                val rect = overlayManager.getGridRect()
                val grid = recognizer.recognize(frame, rect)
                frame.recycle()

                val nonZero = grid.count { it > 0 }
                if (nonZero < 2) {
                    overlayManager.updateInfo("Chờ bảng 2048... (nhận $nonZero ô)")
                    delay(350)
                    continue
                }

                if (prevGrid != null && prevGrid.contentEquals(grid)) {
                    stuckCount++
                    excludedMove = lastMove
                } else {
                    stuckCount = 0
                    excludedMove = null
                }

                val move = ExpectimaxSolver.bestMove(grid, exclude = excludedMove)
                    ?: ExpectimaxSolver.bestMove(grid, exclude = null)

                if (move == null) {
                    overlayManager.updateInfo("Hết nước đi hoặc chưa khớp khung!")
                    delay(500)
                    continue
                }

                val maxTile = grid.maxOrNull() ?: 0
                overlayManager.updateInfo("Max: $maxTile · Vuốt: ${move.label}")

                SwipeAccessibilityService.instance?.swipe(move, rect)
                prevGrid = grid
                lastMove = move

                // Wait for tile slide + spawn animation
                delay(if (stuckCount > 0) 320L else 250L)
            }
        }
    }

    private fun stopLoop() {
        playJob?.cancel()
        playJob = null
        overlayManager.updateInfo("Đã tạm dừng")
    }

    private fun captureBitmap(): Bitmap? {
        val reader = imageReader ?: return null
        val image = reader.acquireLatestImage() ?: return null
        return try {
            val plane = image.planes[0]
            val buffer = plane.buffer
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val rowPadding = rowStride - pixelStride * screenW

            val padded = Bitmap.createBitmap(
                screenW + rowPadding / pixelStride,
                screenH,
                Bitmap.Config.ARGB_8888
            )
            padded.copyPixelsFromBuffer(buffer)
            val cropped = Bitmap.createBitmap(padded, 0, 0, screenW, screenH)
            padded.recycle()
            cropped
        } finally {
            image.close()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        stopLoop()
        scope.cancel()
        overlayManager.destroy()
        recognizer.close()
        virtualDisplay?.release()
        mediaProjection?.stop()
        imageReader?.close()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        const val EXTRA_RESULT_CODE = "result_code"
        const val EXTRA_RESULT_DATA = "result_data"
    }
}
