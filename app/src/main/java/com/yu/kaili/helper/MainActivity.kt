package com.yu.kaili.helper

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.widget.Button
import android.widget.EditText
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity

class MainActivity : AppCompatActivity() {

    private lateinit var btnAccessibility: Button
    private lateinit var btnOverlay: Button
    private lateinit var tvLog: TextView
    private lateinit var swQueue6: Switch
    private lateinit var swFullQueue: Switch
    private lateinit var swEatDrumstick: Switch
    private lateinit var swRandomOffset: Switch
    private lateinit var etThreshold: EditText

    private val projectionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(this, ScreenCaptureService::class.java).apply {
                putExtra("RESULT_CODE", result.resultCode)
                putExtra("DATA", result.data)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(serviceIntent)
            } else {
                startService(serviceIntent)
            }
        } else {
            Toast.makeText(this, "未授予录屏权限，无法识别游戏画面", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        btnAccessibility = findViewById(R.id.btnAccessibility)
        btnOverlay = findViewById(R.id.btnOverlay)
        tvLog = findViewById(R.id.tvLog)
        swQueue6 = findViewById(R.id.swQueue6)
        swFullQueue = findViewById(R.id.swFullQueue)
        swEatDrumstick = findViewById(R.id.swEatDrumstick)
        swRandomOffset = findViewById(R.id.swRandomOffset)
        etThreshold = findViewById(R.id.etThreshold)

        btnAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        btnOverlay.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                val intent = Intent(
                    Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:$packageName")
                )
                startActivity(intent)
            } else {
                Toast.makeText(this, "悬浮窗权限已开启", Toast.LENGTH_SHORT).show()
            }
        }

        findViewById<Button>(R.id.btnStartCapture).setOnClickListener {
            if (AutoClickAccessibilityService.instance == null) {
                Toast.makeText(this, "无障碍未连接！请点第1步关闭再重开一次", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "请先点击第2步授予悬浮窗权限！", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }

            val thresh = etThreshold.text.toString().toDoubleOrNull() ?: 0.82
            ScreenCaptureService.currentConfig = BotConfig(
                queueMax6 = swQueue6.isChecked,
                fullQueue = swFullQueue.isChecked,
                eatDrumstick = swEatDrumstick.isChecked,
                randomOffset = swRandomOffset.isChecked,
                threshold = thresh.coerceIn(0.60, 0.96)
            )

            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            projectionLauncher.launch(mpm.createScreenCaptureIntent())
        }

        ScreenCaptureService.logListener = { msg ->
            appendLog(msg)
        }
    }

    override fun onResume() {
        super.onResume()
        val accReady = AutoClickAccessibilityService.instance != null
        btnAccessibility.text = if (accReady) "1. 无障碍点击服务 [已连接]" else "1. 开启无障碍点击服务 [未连接]"
        val ovReady = Settings.canDrawOverlays(this)
        btnOverlay.text = if (ovReady) "2. 悬浮窗显示权限 [已授予]" else "2. 授予悬浮窗显示权限 [未授予]"
    }

    private fun appendLog(msg: String) {
        runOnUiThread {
            tvLog.append("$msg\n")
        }
    }
}
