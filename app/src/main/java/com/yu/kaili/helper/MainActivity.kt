package com.yu.kaili.helper

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.media.projection.MediaProjectionConfig
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.method.ScrollingMovementMethod
import android.view.View
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.CompoundButton
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Spinner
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

    // 实时步骤编辑器控件（支持展开/收起）
    private lateinit var btnToggleEditor: Button
    private lateinit var layoutEditorContent: LinearLayout
    private lateinit var spStepSelector: Spinner
    private lateinit var tvStepModeHint: TextView
    private lateinit var swStepEnabled: Switch
    private lateinit var etStepDelay: EditText
    private lateinit var etStepThreshold: EditText
    private lateinit var etStepKeyword: EditText
    private lateinit var etStepRoi: EditText
    private var stepList: List<StepConfig> = emptyList()
    private var isEditorExpanded = false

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
            Toast.makeText(this, "未授予录屏权限", Toast.LENGTH_SHORT).show()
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

        btnToggleEditor = findViewById(R.id.btnToggleEditor)
        layoutEditorContent = findViewById(R.id.layoutEditorContent)
        spStepSelector = findViewById(R.id.spStepSelector)
        tvStepModeHint = findViewById(R.id.tvStepModeHint)
        swStepEnabled = findViewById(R.id.swStepEnabled)
        etStepDelay = findViewById(R.id.etStepDelay)
        etStepThreshold = findViewById(R.id.etStepThreshold)
        etStepKeyword = findViewById(R.id.etStepKeyword)
        etStepRoi = findViewById(R.id.etStepRoi)

        val toggleAction = View.OnClickListener {
            isEditorExpanded = !isEditorExpanded
            layoutEditorContent.visibility = if (isEditorExpanded) View.VISIBLE else View.GONE
            btnToggleEditor.text = if (isEditorExpanded) "收起 ▲" else "展开 ▼"
        }
        btnToggleEditor.setOnClickListener(toggleAction)
        findViewById<View>(R.id.layoutEditorHeader).setOnClickListener(toggleAction)

        tvLog.movementMethod = ScrollingMovementMethod()
        tvLog.setOnTouchListener { v, _ ->
            v.parent.requestDisallowInterceptTouchEvent(true)
            false
        }

        setupGlobalSwitchSync()
        setupStepEditor()

        btnAccessibility.setOnClickListener {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        }

        btnOverlay.setOnClickListener {
            if (!Settings.canDrawOverlays(this)) {
                startActivity(Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName")))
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

            syncCurrentConfig()
            val mpm = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
            val captureIntent = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                mpm.createScreenCaptureIntent(MediaProjectionConfig.createConfigForUserChoice())
            } else {
                mpm.createScreenCaptureIntent()
            }
            projectionLauncher.launch(captureIntent)
        }

        ScreenCaptureService.logListener = { msg -> appendLog(msg) }
    }

    private fun setupGlobalSwitchSync() {
        val listener = CompoundButton.OnCheckedChangeListener { _, _ ->
            syncCurrentConfig()
            updateStepModeHint(StepConfigManager.selectedTestStep)
        }
        swQueue6.setOnCheckedChangeListener(listener)
        swFullQueue.setOnCheckedChangeListener(listener)
        swEatDrumstick.setOnCheckedChangeListener(listener)
        swRandomOffset.setOnCheckedChangeListener(listener)
        syncCurrentConfig()
    }

    private fun syncCurrentConfig() {
        ScreenCaptureService.currentConfig = BotConfig(
            queueMax6 = swQueue6.isChecked,
            fullQueue = swFullQueue.isChecked,
            eatDrumstick = swEatDrumstick.isChecked,
            randomOffset = swRandomOffset.isChecked
        )
    }

    private fun updateStepModeHint(stepNum: Int) {
        val cfg = ScreenCaptureService.currentConfig
        val hint = when (stepNum) {
            1 -> "联动状态：全设备识图点击放大镜图标（自动适配手机/平板/模拟器）"
            6 -> if (cfg.queueMax6) {
                "联动状态：已开【队列上限为6】，挂机时跳过本步（单步测仍可用）"
            } else {
                "联动状态：正常启用，识别【行军队列】弹窗并关闭返回"
            }
            7 -> if (cfg.fullQueue) {
                "联动状态：满队列滚动发车模式，挂机时跳过选凯莉"
            } else {
                "联动状态：省体力用凯莉模式，正常执行选择凯莉队伍"
            }
            8, 14 -> if (cfg.fullQueue) {
                "联动状态：满队列滚动发车 → 挂机与单步测均跳过凯莉头像，直接识别出征"
            } else {
                "联动状态：省体力用凯莉 → 挂机与单步测均先校验凯莉头像，再点击出征"
            }
            in 11..16 -> if (!cfg.eatDrumstick) {
                "联动状态：日常清体力模式，挂机时跳过步骤 11-16（单步测仍可用）"
            } else {
                "联动状态：自动补体力已开启，正常执行啃鸡腿流程"
            }
            else -> if (cfg.fullQueue) {
                "当前全局模式：满队列滚动发车（修改参数后点保存即实时生效）"
            } else {
                "当前全局模式：省体力用凯莉（修改参数后点保存即实时生效）"
            }
        }
        tvStepModeHint.text = hint
    }

    private fun setupStepEditor() {
        stepList = StepConfigManager.loadAll(this)
        val adapter = ArrayAdapter(this, android.R.layout.simple_spinner_dropdown_item, stepList.map { it.name })
        spStepSelector.adapter = adapter
        spStepSelector.setSelection(0) // 默认定位到 01 点击放大镜方便立刻验证新模板

        spStepSelector.onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                val sc = stepList[position]
                StepConfigManager.selectedTestStep = sc.stepNum
                bindStepToEditor(sc)
                updateStepModeHint(sc.stepNum)
            }
            override fun onNothingSelected(parent: AdapterView<*>?) {}
        }

        findViewById<Button>(R.id.btnSaveStep).setOnClickListener {
            val pos = spStepSelector.selectedItemPosition
            val cur = stepList[pos]
            val updated = cur.copy(
                enabled = swStepEnabled.isChecked,
                preDelaySec = etStepDelay.text.toString().toDoubleOrNull() ?: cur.preDelaySec,
                threshold = (etStepThreshold.text.toString().toDoubleOrNull() ?: cur.threshold).coerceIn(0.40, 0.98),
                keyword = etStepKeyword.text.toString().trim(),
                roi = etStepRoi.text.toString().trim()
            )
            StepConfigManager.saveStep(this, updated)
            stepList = StepConfigManager.loadAll(this)
            appendLog("[已保存] ${updated.name}: 等待=${updated.preDelaySec}s, 阈值=${updated.threshold}, 启用=${updated.enabled}")
            Toast.makeText(this, "已即时生效（无需重启或重编译）", Toast.LENGTH_SHORT).show()
        }

        findViewById<Button>(R.id.btnResetSteps).setOnClickListener {
            stepList = StepConfigManager.resetAll(this)
            val cur = stepList[spStepSelector.selectedItemPosition]
            bindStepToEditor(cur)
            updateStepModeHint(cur.stepNum)
            appendLog("[重置] 已恢复全部 21 步默认参数")
            Toast.makeText(this, "已恢复默认参数", Toast.LENGTH_SHORT).show()
        }
    }

    private fun bindStepToEditor(sc: StepConfig) {
        swStepEnabled.isChecked = sc.enabled
        etStepDelay.setText(sc.preDelaySec.toString())
        etStepThreshold.setText(sc.threshold.toString())
        etStepKeyword.setText(sc.keyword)
        etStepRoi.setText(sc.roi)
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
            if (tvLog.lineCount > 200) {
                val text = tvLog.text.toString()
                tvLog.text = text.substring(text.length / 2)
            }
            tvLog.append("$msg\n")
            tvLog.post {
                val layout = tvLog.layout ?: return@post
                val scrollY = layout.getLineTop(tvLog.lineCount) - tvLog.height + tvLog.totalPaddingTop + tvLog.totalPaddingBottom
                if (scrollY > 0) {
                    tvLog.scrollTo(0, scrollY)
                }
            }
        }
    }
}
