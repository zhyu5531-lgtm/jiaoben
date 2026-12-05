package com.yu.kaili.helper

import android.content.Context
import org.json.JSONObject

data class StepConfig(
    val stepNum: Int,
    val name: String,
    var enabled: Boolean = true,
    var preDelaySec: Double = 0.5,
    var threshold: Double = 0.80,
    var keyword: String = "",
    var roi: String = ""
)

object StepConfigManager {
    private const val PREF_NAME = "kaili_step_configs_v3"
    var selectedTestStep: Int = 6 // 默认选中步骤 06 方便用户立刻调试

    private val defaultSteps = listOf(
        StepConfig(1, "01 点击放大镜", true, 0.5, 0.80, "7.2%,52.7%", ""),
        StepConfig(2, "02 点击高级感染体", true, 0.5, 0.78, "", "1% 52.1% 100% 65.9%"),
        StepConfig(3, "03 搜索感染体(OCR)", true, 0.5, 0.80, "搜索", "61.9% 89.9% 98.5% 99.3%"),
        StepConfig(4, "04 集结感染体(图+OCR)", true, 2.0, 0.80, "集结", "34% 30.8% 66.5% 40.1%"),
        StepConfig(5, "05 发起集结(OCR)", true, 0.5, 0.80, "发起集结", "28% 62.3% 70.1% 72.1%"),
        StepConfig(6, "06 判定队列(防误触)", true, 0.5, 0.82, "行军队列", "80.9% 27.5% 97.8% 38.3%"),
        StepConfig(7, "07 选择凯莉队伍", true, 0.5, 0.80, "", "0.5% 79.9% 99.9% 84.9%"),
        StepConfig(8, "08 出征(头像+OCR)", true, 0.5, 0.80, "出征", "36.7% 91.3% 64% 97.6%"),
        StepConfig(9, "09 判定撞车", true, 0.5, 0.82, "", "9.3% 52.9% 52.2% 68.2%"),
        StepConfig(10, "10 返回重启", true, 0.5, 0.82, "", "0% 90.8% 20% 99.9%"),
        StepConfig(11, "11 使用鸡腿(色+图)", true, 0.5, 0.80, "#5691cb", "64.8% 33.9% 93.2% 45.6%"),
        StepConfig(12, "12 补满鸡腿", true, 0.5, 0.72, "", "44.6% 32.2% 68.4% 47.6%"),
        StepConfig(13, "13 退出界面", true, 0.5, 0.82, "", "84.4% 4.1% 99.6% 15%"),
        StepConfig(14, "14 补体力再出征", true, 0.5, 0.80, "出征", "36.7% 91.3% 64% 97.6%"),
        StepConfig(15, "15 判定撞车", true, 0.5, 0.82, "", "9.3% 52.9% 52.2% 68.2%"),
        StepConfig(16, "16 返回重启", true, 0.5, 0.82, "", "0% 90.8% 20% 99.9%"),
        StepConfig(17, "17 点击治疗", true, 0.5, 0.78, "", "71.3% 52.7% 99.7% 85.6%"),
        StepConfig(18, "18 免费治疗", true, 0.5, 0.82, "", "25.3% 72.4% 74.9% 85.2%"),
        StepConfig(19, "19 超额度治疗(OCR)", true, 1.0, 0.80, "治疗", "46.7% 58.6% 100% 100%"),
        StepConfig(20, "20 军团互助(OCR)", true, 1.0, 0.80, "军团互助", "43.1% 66.1% 99.7% 94.5%"),
        StepConfig(21, "21 退出治疗", true, 0.5, 0.82, "", "86.9% 9.1% 96.5% 13.5%")
    )

    private val liveMap = mutableMapOf<Int, StepConfig>()

    fun loadAll(context: Context): List<StepConfig> {
        val prefs = context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
        liveMap.clear()
        for (def in defaultSteps) {
            val savedJson = prefs.getString("step_${def.stepNum}", null)
            val cfg = if (savedJson != null) {
                try {
                    val obj = JSONObject(savedJson)
                    StepConfig(
                        stepNum = def.stepNum,
                        name = def.name,
                        enabled = obj.optBoolean("enabled", def.enabled),
                        preDelaySec = obj.optDouble("preDelaySec", def.preDelaySec),
                        threshold = obj.optDouble("threshold", def.threshold),
                        keyword = obj.optString("keyword", def.keyword),
                        roi = obj.optString("roi", def.roi)
                    )
                } catch (_: Exception) {
                    def.copy()
                }
            } else {
                def.copy()
            }
            liveMap[def.stepNum] = cfg
        }
        return (1..21).map { liveMap[it]!! }
    }

    fun get(context: Context, stepNum: Int): StepConfig {
        if (liveMap.isEmpty()) loadAll(context)
        return liveMap[stepNum] ?: defaultSteps.first { it.stepNum == stepNum }.copy()
    }

    fun saveStep(context: Context, cfg: StepConfig) {
        liveMap[cfg.stepNum] = cfg
        val obj = JSONObject().apply {
            put("enabled", cfg.enabled)
            put("preDelaySec", cfg.preDelaySec)
            put("threshold", cfg.threshold)
            put("keyword", cfg.keyword)
            put("roi", cfg.roi)
        }
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString("step_${cfg.stepNum}", obj.toString())
            .apply()
    }

    fun resetAll(context: Context): List<StepConfig> {
        context.getSharedPreferences(PREF_NAME, Context.MODE_PRIVATE).edit().clear().apply()
        return loadAll(context)
    }
}
