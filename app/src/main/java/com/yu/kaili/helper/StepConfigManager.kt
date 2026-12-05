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
    private const val PREF_NAME = "kaili_step_configs_v5"
    var selectedTestStep: Int = 1

    private val defaultSteps = listOf(
        StepConfig(1, "01 点击放大镜(识图)", true, 0.5, 0.75, "", "0% 30% 20% 80%"),
        StepConfig(2, "02 点击高级感染体", true, 0.5, 0.78, "", "0% 50% 100% 80%"),
        StepConfig(3, "03 搜索感染体(OCR)", true, 0.5, 0.80, "搜索", "60% 80% 100% 100%"),
        StepConfig(4, "04 集结感染体(图+OCR)", true, 2.0, 0.80, "集结", "30% 30% 70% 45%"),
        StepConfig(5, "05 发起集结(OCR)", true, 0.5, 0.80, "发起集结", "25% 60% 75% 75%"),
        StepConfig(6, "06 判定队列(防误触)", true, 0.5, 0.82, "行军队列", "75% 25% 100% 40%"),
        StepConfig(7, "07 选择凯莉队伍", true, 0.5, 0.80, "", "0% 70% 100% 90%"),
        StepConfig(8, "08 出征(随模式切换)", true, 1.5, 0.80, "出征", "25% 90% 75% 100%"),
        StepConfig(9, "09 判定撞车", true, 0.5, 0.82, "", "10% 45% 60% 70%"),
        StepConfig(10, "10 返回重启", true, 0.5, 0.82, "", "0% 70% 20% 100%"),
        StepConfig(11, "11 使用鸡腿(色+图)", true, 0.5, 0.80, "#5691cb", "60% 30% 95% 40%"),
        StepConfig(12, "12 补满鸡腿", true, 0.5, 0.72, "", "40% 30% 70% 40%"),
        StepConfig(13, "13 退出界面", true, 0.5, 0.82, "", "80% 0% 100% 30%"),
        StepConfig(14, "14 补体力再出征", true, 1.0, 0.80, "出征", "25% 90% 75% 100%"),
        StepConfig(15, "15 判定撞车", true, 0.5, 0.82, "", "10% 45% 60% 70%"),
        StepConfig(16, "16 返回重启", true, 0.5, 0.82, "", "0% 70% 20% 100%"),
        StepConfig(17, "17 点击治疗", true, 0.5, 0.78, "", "70% 50% 100% 100%"),
        StepConfig(18, "18 免费治疗", true, 0.5, 0.82, "", "25% 70% 80% 90%"),
        StepConfig(19, "19 超额度治疗(OCR)", true, 1.0, 0.80, "治疗", "45% 55% 100% 100%"),
        StepConfig(20, "20 军团互助(OCR)", true, 1.0, 0.80, "军团互助", "45% 55% 100% 100%"),
        StepConfig(21, "21 退出治疗", true, 0.5, 0.82, "", "80% 2% 100% 50%")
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
