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

    private lateinit var tvLog: TextView
    private lateinit var swQueue6: Switch
    private lateinit var swSaveStamina: Switch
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
            appendLog("屏幕捕获与离线 OCR 已就绪，悬浮窗已开启。")
        } else {
            Toast.makeText(this, "未授予录屏权限，无法识别游戏画面", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        tvLog = findViewById(R.id.tvLog)
        swQueue6 = findViewById(R.id.swQueue6)
        swSaveStamina = findViewById(R.id.swSaveStamina)
        swRandomOffset = findViewById(R.id.swRandomOffset)
        etThreshold = findViewById(R.id.etThreshold)

        findViewById<Button>(R.id.btnAccessibility).setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        findViewById<Button>(R.id.btnOverlay).setOnClickListener {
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
                Toast.makeText(this, "请先点击第1步开启无障碍服务！", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }
            if (!Settings.canDrawOverlays(this)) {
                Toast.makeText(this, "请先点击第2步授予悬浮窗权限！", Toast.LENGTH_LONG).show()
                return@setOnClickListener
            }

            val thresh = etThreshold.text.toString().toDoubleOrNull() ?: 0.82
            ScreenCaptureService.currentConfig = BotConfig(
                queueMax6 = swQueue6.isChecked,
                saveStamina = swSaveStamina.isChecked,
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

    private fun appendLog(msg: String) {
        tvLog.append("$msg\n")
    }
}
