package com.yu.kaili.helper

import android.app.*
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class ScreenCaptureService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var engine: KailiScriptEngine? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var latestBitmap: Bitmap? = null

    companion object {
        var currentConfig = BotConfig()
        var logListener: ((String) -> Unit)? = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForegroundNotification()
        val resultCode = intent?.getIntExtra("RESULT_CODE", Activity.RESULT_CANCELED) ?: Activity.RESULT_CANCELED
        val data: Intent? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent?.getParcelableExtra("DATA", Intent::class.java)
        } else {
            @Suppress("DEPRECATION")
            intent?.getParcelableExtra("DATA")
        }

        if (resultCode == Activity.RESULT_OK && data != null) {
            setupMediaProjection(resultCode, data)
            showFloatingOverlay()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundNotification() {
        val channelId = "kaili_capture_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "锦鲤凯莉屏幕识别服务", NotificationManager.IMPORTANCE_LOW)
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
        }
        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("悬浮窗已启动，切回游戏点击“开始”即可挂机")
            .setSmallIcon(R.drawable.ic_launcher)
            .build()
        startForeground(1001, notification)
    }

    private fun setupMediaProjection(resultCode: Int, data: Intent) {
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = mpm.getMediaProjection(resultCode, data)

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        val screenW = metrics.widthPixels
        val screenH = metrics.heightPixels
        val density = metrics.densityDpi

        imageReader = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 2)
        imageReader?.setOnImageAvailableListener({ reader ->
            val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                val plane = img.planes[0]
                val buffer = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * screenW
                val bmp = Bitmap.createBitmap(
                    screenW + rowPadding / pixelStride,
                    screenH,
                    Bitmap.Config.ARGB_8888
                )
                bmp.copyPixelsFromBuffer(buffer)
                val cropped = Bitmap.createBitmap(bmp, 0, 0, screenW, screenH)
                if (bmp != cropped) bmp.recycle()
                latestBitmap = cropped
            } catch (_: Exception) {
            } finally {
                img.close()
            }
        }, mainHandler)

        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "KailiScreenCapture",
            screenW, screenH, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, null
        )
    }

    private fun showFloatingOverlay() {
        if (overlayView != null) return
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val view = LayoutInflater.from(this).inflate(R.layout.floating_panel, null)
        val tvStatus = view.findViewById<TextView>(R.id.tvFloatStatus)
        val btnToggle = view.findViewById<Button>(R.id.btnFloatToggle)
        val btnClose = view.findViewById<Button>(R.id.btnFloatClose)

        engine = KailiScriptEngine(
            context = this,
            screenProvider = { latestBitmap },
            statusCallback = { stepMsg, loops ->
                mainHandler.post {
                    tvStatus.text = "$stepMsg | ${loops}轮"
                    logListener?.invoke("[$loops] $stepMsg")
                }
            }
        )

        btnToggle.setOnClickListener {
            val eng = engine ?: return@setOnClickListener
            if (eng.isRunning) {
                eng.stop()
                btnToggle.text = "开始"
                btnToggle.backgroundTintList = ContextCompat.getColorStateList(this, R.color.btn_start)
            } else {
                if (AutoClickAccessibilityService.instance == null) {
                    tvStatus.text = "请先开启无障碍!"
                    return@setOnClickListener
                }
                eng.start(currentConfig)
                btnToggle.text = "暂停"
                btnToggle.backgroundTintList = ContextCompat.getColorStateList(this, R.color.btn_stop)
            }
        }

        btnClose.setOnClickListener {
            engine?.stop()
            stopSelf()
        }

        val layoutFlag = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutFlag,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = 24
            y = 220
        }

        view.setOnTouchListener(object : View.OnTouchListener {
            private var initialX = 0
            private var initialY = 0
            private var touchX = 0f
            private var touchY = 0f

            override fun onTouch(v: View, event: MotionEvent): Boolean {
                when (event.action) {
                    MotionEvent.ACTION_DOWN -> {
                        initialX = params.x
                        initialY = params.y
                        touchX = event.rawX
                        touchY = event.rawY
                        return true
                    }
                    MotionEvent.ACTION_MOVE -> {
                        params.x = initialX + (event.rawX - touchX).toInt()
                        params.y = initialY + (event.rawY - touchY).toInt()
                        windowManager?.updateViewLayout(view, params)
                        return true
                    }
                }
                return false
            }
        })

        overlayView = view
        windowManager?.addView(view, params)
    }

    override fun onDestroy() {
        super.onDestroy()
        engine?.stop()
        overlayView?.let { windowManager?.removeView(it) }
        overlayView = null
        virtualDisplay?.release()
        imageReader?.close()
        mediaProjection?.stop()
    }
}
