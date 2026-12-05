package com.yu.kaili.helper

import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.Looper
import android.util.DisplayMetrics
import android.util.TypedValue
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

class ScreenCaptureService : Service() {

    private var mediaProjection: MediaProjection? = null
    private var virtualDisplay: VirtualDisplay? = null
    private var imageReader: ImageReader? = null
    private var captureThread: HandlerThread? = null
    private var captureHandler: Handler? = null
    private var lastFrameTimeMs: Long = 0L
    private var screenWidthPx: Int = 1440

    private var windowManager: WindowManager? = null
    private var overlayView: View? = null
    private var engine: KailiScriptEngine? = null
    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var latestBitmap: Bitmap? = null

    companion object {
        @Volatile
        var currentConfig = BotConfig()
        var logListener: ((String) -> Unit)? = null
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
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
                logListener?.invoke("[成功] 录屏(10fps)与悬浮窗已就绪，可点【开始】挂机或【单步测】调试。")
            } else {
                stopSelf()
            }
        } catch (e: Throwable) {
            logListener?.invoke("[启动异常] ${e.javaClass.simpleName}: ${e.message}")
            stopSelf()
        }
        return START_NOT_STICKY
    }

    private fun startForegroundNotification() {
        val channelId = "kaili_capture_channel"
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(channelId, "开炮感染体助手识别服务", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
        val notification = NotificationCompat.Builder(this, channelId)
            .setContentTitle(getString(R.string.app_name))
            .setContentText("悬浮窗运行中，支持一键挂机与实时单步测试")
            .setSmallIcon(R.drawable.ic_launcher)
            .build()

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(1001, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(1001, notification)
        }
    }

    private fun setupMediaProjection(resultCode: Int, data: Intent) {
        val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        mediaProjection = mpm.getMediaProjection(resultCode, data)
        mediaProjection?.registerCallback(object : MediaProjection.Callback() {
            override fun onStop() {
                mainHandler.post { stopSelf() }
            }
        }, mainHandler)

        val wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val metrics = DisplayMetrics()
        @Suppress("DEPRECATION")
        wm.defaultDisplay.getRealMetrics(metrics)
        val screenW = metrics.widthPixels.coerceAtLeast(1)
        val screenH = metrics.heightPixels.coerceAtLeast(1)
        val density = metrics.densityDpi
        screenWidthPx = screenW

        captureThread = HandlerThread("KailiCaptureThread").apply { start() }
        captureHandler = Handler(captureThread!!.looper)

        imageReader = ImageReader.newInstance(screenW, screenH, PixelFormat.RGBA_8888, 2)
        imageReader?.setOnImageAvailableListener({ reader ->
            val img = reader.acquireLatestImage() ?: return@setOnImageAvailableListener
            try {
                // 10fps 限流（每 100ms 最多解码 1 帧）
                val now = System.currentTimeMillis()
                if (now - lastFrameTimeMs < 100L && latestBitmap != null) {
                    return@setOnImageAvailableListener
                }
                lastFrameTimeMs = now

                val plane = img.planes[0]
                val buffer = plane.buffer
                val pixelStride = plane.pixelStride
                val rowStride = plane.rowStride
                val rowPadding = rowStride - pixelStride * screenW
                val rawW = screenW + rowPadding / pixelStride
                val bmp = Bitmap.createBitmap(rawW, screenH, Bitmap.Config.ARGB_8888)
                bmp.copyPixelsFromBuffer(buffer)
                val cropped = Bitmap.createBitmap(bmp, 0, 0, minOf(screenW, bmp.width), minOf(screenH, bmp.height))
                if (bmp != cropped) bmp.recycle()
                latestBitmap = cropped
            } catch (_: Throwable) {
            } finally {
                img.close()
            }
        }, captureHandler)

        virtualDisplay = mediaProjection?.createVirtualDisplay(
            "KailiScreenCapture",
            screenW, screenH, density,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            imageReader?.surface, null, captureHandler
        )
    }

    private fun makePillBg(colorInt: Int, radiusPx: Float): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(colorInt)
        }
    }

    private fun showFloatingOverlay() {
        if (overlayView != null) return
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager

        val themedContext = ContextThemeWrapper(
            this,
            com.google.android.material.R.style.Theme_MaterialComponents_Light_NoActionBar
        )
        val view = LayoutInflater.from(themedContext).inflate(R.layout.floating_panel, null)
        val tvStatus = view.findViewById<TextView>(R.id.tvFloatStatus)
        val btnToggle = view.findViewById<Button>(R.id.btnFloatToggle)
        val btnTest = view.findViewById<Button>(R.id.btnFloatTest)
        val btnClose = view.findViewById<Button>(R.id.btnFloatClose)

        // 纯按屏幕实际像素缩放，完全无视 DPI；1080P/720P 自动更紧凑
        val unit = when {
            screenWidthPx <= 800 -> (screenWidthPx / 1800f).coerceAtLeast(0.38f)
            screenWidthPx <= 1150 -> screenWidthPx / 1850f
            else -> (screenWidthPx / 1550f).coerceAtMost(1.1f)
        }

        // 黑框背景 40% 不透明度（通透不遮挡），圆角随分辨率缩放
        view.background = makePillBg(Color.parseColor("#660F172A"), 16f * unit)
        val rootPad = (12 * unit).toInt().coerceAtLeast(5)
        view.setPadding(rootPad, rootPad, rootPad, rootPad)

        tvStatus.setTextSize(TypedValue.COMPLEX_UNIT_PX, (26f * unit).coerceAtLeast(12f))
        tvStatus.maxWidth = (360 * unit).toInt().coerceAtLeast(160)

        val btnRow = btnToggle.parent as LinearLayout
        val rowLp = btnRow.layoutParams as LinearLayout.LayoutParams
        rowLp.topMargin = (8 * unit).toInt().coerceAtLeast(4)
        btnRow.layoutParams = rowLp

        val btnRadius = 9f * unit
        fun styleBtn(btn: Button, colorInt: Int, widthPx: Float, marginStartPx: Float) {
            btn.backgroundTintList = null
            btn.background = makePillBg(colorInt, btnRadius)
            btn.alpha = 0.85f
            btn.minWidth = 0
            btn.minimumWidth = 0
            btn.minHeight = 0
            btn.minimumHeight = 0
            btn.setPadding(0, 0, 0, 0)
            btn.gravity = Gravity.CENTER
            btn.setTextSize(TypedValue.COMPLEX_UNIT_PX, (24f * unit).coerceAtLeast(11f))
            val lp = btn.layoutParams as LinearLayout.LayoutParams
            lp.width = (widthPx * unit).toInt().coerceAtLeast(44)
            lp.height = (54 * unit).toInt().coerceAtLeast(26)
            lp.marginStart = (marginStartPx * unit).toInt()
            btn.layoutParams = lp
        }

        val startColor = ContextCompat.getColor(this, R.color.btn_start)
        val stopColor = ContextCompat.getColor(this, R.color.btn_stop)
        val testColor = ContextCompat.getColor(this, R.color.btn_test)
        val closeColor = Color.parseColor("#475569")

        styleBtn(btnToggle, startColor, 96f, 0f)
        styleBtn(btnTest, testColor, 114f, 8f)
        styleBtn(btnClose, closeColor, 84f, 8f)

        engine = KailiScriptEngine(
            context = this,
            screenProvider = { latestBitmap },
            configProvider = { currentConfig },
            statusCallback = { stepMsg, loops ->
                mainHandler.post {
                    tvStatus.text = "$stepMsg · ${loops}轮"
                    logListener?.invoke("[$loops] $stepMsg")
                }
            }
        )

        btnToggle.setOnClickListener {
            val eng = engine ?: return@setOnClickListener
            if (eng.isRunning) {
                eng.stop()
                btnToggle.text = "开始"
                btnToggle.background = makePillBg(startColor, btnRadius)
            } else {
                if (AutoClickAccessibilityService.instance == null) {
                    tvStatus.text = "无障碍未连接!"
                    return@setOnClickListener
                }
                eng.start()
                btnToggle.text = "暂停"
                btnToggle.background = makePillBg(stopColor, btnRadius)
            }
        }

        btnTest.setOnClickListener {
            val eng = engine ?: return@setOnClickListener
            val targetStep = StepConfigManager.selectedTestStep
            val modeTag = if (currentConfig.fullQueue) "全队列" else "省体力"
            tvStatus.text = "测步${targetStep}($modeTag)..."
            eng.testSingleStep(targetStep)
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
            x = (14 * unit).toInt()
            y = (16 * unit).toInt()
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
        overlayView?.let { try { windowManager?.removeView(it) } catch (_: Throwable) {} }
        overlayView = null
        virtualDisplay?.release()
        imageReader?.close()
        mediaProjection?.stop()
        captureThread?.quitSafely()
        captureThread = null
        captureHandler = null
    }
}
