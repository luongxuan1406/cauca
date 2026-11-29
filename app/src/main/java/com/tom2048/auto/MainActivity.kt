package com.tom2048.auto

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat

class MainActivity : AppCompatActivity() {

    private lateinit var tvOverlayStatus: TextView
    private lateinit var tvAccessStatus: TextView

    private val screenCaptureLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val svcIntent = Intent(this, AutoPlayService::class.java).apply {
                putExtra(AutoPlayService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(AutoPlayService.EXTRA_RESULT_DATA, result.data)
            }
            ContextCompat.startForegroundService(this, svcIntent)
            Toast.makeText(this, "Đã bật thanh điều khiển nổi!", Toast.LENGTH_SHORT).show()
        } else {
            Toast.makeText(this, "Bạn cần cấp quyền chụp màn hình để chạy auto.", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvOverlayStatus = findViewById(R.id.tvOverlayStatus)
        tvAccessStatus = findViewById(R.id.tvAccessStatus)

        findViewById<Button>(R.id.btnOverlayPerm).setOnClickListener {
            val intent = Intent(
                Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:$packageName")
            )
            startActivity(intent)
        }

        findViewById<Button>(R.id.btnAccessPerm).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        findViewById<Button>(R.id.btnStartOverlay).setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "Hãy cấp quyền Overlay trước!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            if (!SwipeAccessibilityService.isEnabled(this)) {
                Toast.makeText(this, "Hãy bật Trợ năng 'Tom 2048 Auto Swipe' trước!", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }
            val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            screenCaptureLauncher.launch(mgr.createScreenCaptureIntent())
        }

        findViewById<Button>(R.id.btnStopOverlay).setOnClickListener {
            stopService(Intent(this, AutoPlayService::class.java))
            Toast.makeText(this, "Đã tắt dịch vụ auto.", Toast.LENGTH_SHORT).show()
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
                != PackageManager.PERMISSION_GRANTED
            ) {
                ActivityCompat.requestPermissions(
                    this,
                    arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                    100
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        val hasOverlay = Settings.canDrawOverlays(this)
        val hasAccess = SwipeAccessibilityService.isEnabled(this)

        tvOverlayStatus.text = "1. Quyền hiển thị trên ứng dụng khác: " +
            if (hasOverlay) "Đã cấp ✓" else "Chưa cấp"
        tvAccessStatus.text = "2. Quyền Trợ năng (Tự động vuốt): " +
            if (hasAccess) "Đã bật ✓" else "Chưa bật"
    }
}
