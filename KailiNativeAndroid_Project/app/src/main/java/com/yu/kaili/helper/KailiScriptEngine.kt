package com.yu.kaili.helper

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.*
import kotlin.math.roundToInt
import kotlin.random.Random

data class BotConfig(
    val queueMax6: Boolean = false,
    val saveStamina: Boolean = true,
    val randomOffset: Boolean = true,
    val threshold: Double = 0.88
)

class KailiScriptEngine(
    context: Context,
    private val screenProvider: () -> Bitmap?,
    private val statusCallback: (String, Int) -> Unit
) {
    private val matcher = ImageMatcher(context)
    private var job: Job? = null
    private val scope = CoroutineScope(Dispatchers.Default + SupervisorJob())
    var isRunning = false
        private set
    var loopCount = 0
        private set

    fun start(config: BotConfig) {
        if (isRunning) return
        isRunning = true
        job = scope.launch {
            statusCallback("运行中: 准备开始", loopCount)
            delay(1500)
            while (isActive && isRunning) {
                try {
                    runSingleCycle(config)
                    loopCount++
                } catch (e: CancellationException) {
                    break
                } catch (e: Exception) {
                    statusCallback("异常: ${e.message}", loopCount)
                    delay(1000)
                }
            }
            statusCallback("已暂停", loopCount)
        }
    }

    fun stop() {
        isRunning = false
        job?.cancel()
        statusCallback("已停止", loopCount)
    }

    private suspend fun waitSec(seconds: Double, config: BotConfig) {
        val baseMs = (seconds * 1000).toLong()
        val extra = if (config.randomOffset) Random.nextLong(40L, 180L) else 0L
        delay(baseMs + extra)
    }

    private fun tapPercent(px: Double, py: Double, screenW: Int, screenH: Int, config: BotConfig) {
        val x = (px / 100.0 * screenW).roundToInt()
        val y = (py / 100.0 * screenH).roundToInt()
        AutoClickAccessibilityService.instance?.performTap(x, y, config.randomOffset)
    }

    private fun tapPoint(x: Int, y: Int, config: BotConfig) {
        AutoClickAccessibilityService.instance?.performTap(x, y, config.randomOffset)
    }

    private suspend fun checkImgAndTapPercent(
        stepLabel: String,
        condFile: String,
        baseW: Int,
        baseH: Int,
        limitArea: String,
        px: Double,
        py: Double,
        delaySec: Double,
        config: BotConfig
    ): Boolean {
        val bmp = screenProvider() ?: return false
        val m = matcher.findTemplate(bmp, condFile, baseW, baseH, limitArea, config.threshold)
        if (m != null) {
            statusCallback(stepLabel, loopCount)
            tapPercent(px, py, bmp.width, bmp.height, config)
            if (delaySec > 0) waitSec(delaySec, config)
            return true
        }
        return false
    }

    private suspend fun checkImgAndTapImg(
        stepLabel: String,
        condFile: String,
        clickFile: String,
        baseW: Int,
        baseH: Int,
        limitArea: String,
        delaySec: Double,
        config: BotConfig
    ): Boolean {
        val bmp = screenProvider() ?: return false
        val mCond = matcher.findTemplate(bmp, condFile, baseW, baseH, limitArea, config.threshold)
        if (mCond != null) {
            val mClick = matcher.findTemplate(bmp, clickFile, baseW, baseH, limitArea, config.threshold) ?: mCond
            statusCallback(stepLabel, loopCount)
            tapPoint(mClick.x, mClick.y, config)
            if (delaySec > 0) waitSec(delaySec, config)
            return true
        }
        return false
    }

    private suspend fun runSingleCycle(config: BotConfig) {
        val initialBmp = screenProvider()
        val W = initialBmp?.width ?: 1260
        val H = initialBmp?.height ?: 2680

        // Step 01: 点击放大镜 (6.7%, 61.3%)
        statusCallback("01 点击放大镜", loopCount)
        tapPercent(6.7, 61.3, W, H, config)
        waitSec(1.0, config)

        // Step 02: 点击高级感染体
        checkImgAndTapImg(
            "02 点击高级感染体",
            "step02_点击高级感染体_cond.jpg",
            "step02_点击高级感染体_click.jpg",
            1260, 2680, "0.7% 59.5% 99.7% 73.2%", 1.0, config
        )

        // Step 03: 搜索感染体
        checkImgAndTapPercent(
            "03 搜索感染体",
            "step03_搜索感染体_cond.png",
            1260, 2680, "59.1% 83.3% 99.7% 100%", 81.0, 95.3, 1.0, config
        )

        // Step 04: 集结感染体 (延迟 2s)
        checkImgAndTapPercent(
            "04 集结感染体",
            "step04_集结感染体_cond.png",
            1260, 2680, "13.3% 27.5% 86.7% 44.6%", 50.1, 36.6, 2.0, config
        )

        // Step 05: 发起集结
        checkImgAndTapPercent(
            "05 发起集结",
            "step05_发起集结_cond.png",
            1260, 2680, "14.3% 60.4% 84% 71%", 50.6, 66.3, 1.0, config
        )

        // Step 06: 判定队列 (队列上限非6时启用，满队列则关闭并跳回Step 01)
        if (!config.queueMax6) {
            val qFull = checkImgAndTapImg(
                "06 队列已满返回",
                "step06_判定队列_cond.png",
                "step06_判定队列_click.png",
                1260, 2680, "81.2% 33.6% 97.7% 39.8%", 1.0, config
            )
            if (qFull) return
        }

        // Step 07: 选择凯莉队伍 (省体力模式启用；未找到则跳回Step 01)
        if (config.saveStamina) {
            val picked = checkImgAndTapPercent(
                "07 选择凯莉队伍",
                "step07_选择凯莉队伍_cond.png",
                1260, 2680, "0% 84% 98.3% 88.1%", 5.7, 86.0, 1.0, config
            )
            if (!picked) return
        }

        // Step 08: 出征 (同时满足出征按钮 + 凯莉头像)
        val bmp8 = screenProvider() ?: return
        val c8_1 = matcher.findTemplate(bmp8, "step08_出征_cond1.png", 1260, 2680, "27.7% 88.6% 72.9% 100%", config.threshold) != null
        val c8_2 = if (config.saveStamina) {
            matcher.findTemplate(bmp8, "step08_出征_cond2.jpg", 1260, 2680, "0.8% 9.6% 37.8% 33%", config.threshold) != null
        } else true

        if (c8_1 && c8_2) {
            statusCallback("08 点击出征", loopCount)
            tapPercent(50.5, 95.8, bmp8.width, bmp8.height, config)
            waitSec(1.0, config)
        } else {
            return
        }

        // Step 09 & 10: 判定撞车 & 返回重启
        checkImgAndTapImg(
            "09 判定撞车",
            "step09_判定撞车_cond.png",
            "step09_判定撞车_click.png",
            1260, 2680, "7.9% 53.5% 50.8% 68.8%", 1.0, config
        )
        if (checkImgAndTapImg(
                "10 返回重启",
                "step10_返回重启_cond.png",
                "step10_返回重启_click.png",
                1260, 2680, "0% 90.8% 20% 99.9%", 1.0, config
            )
        ) {
            return
        }

        // Step 11: 使用鸡腿 (颜色 #5691cb + 点击图片)
        val bmp11 = screenProvider() ?: return
        val hasBlueColor = matcher.checkColorInRegion(bmp11, "65.1% 39.4% 92.8% 47.6%", "#5691cb", 84)
        val click11 = matcher.findTemplate(bmp11, "step11_使用鸡腿_click.png", 1260, 2680, "65.1% 39.4% 92.8% 47.6%", config.threshold)
        if (hasBlueColor && click11 != null) {
            statusCallback("11 使用鸡腿", loopCount)
            tapPoint(click11.x, click11.y, config)
            waitSec(1.0, config)
        } else {
            return
        }

        // Step 12: 补满鸡腿
        checkImgAndTapImg(
            "12 补满鸡腿",
            "step12_补满鸡腿_cond.png",
            "step12_补满鸡腿_click.png",
            1260, 2680, "44.2% 38.6% 69.4% 50.3%", 1.0, config
        )

        // Step 13: 退出界面 (1440x3200 基准)
        checkImgAndTapImg(
            "13 退出补给弹窗",
            "step13_退出界面_cond.png",
            "step13_退出界面_click.png",
            1440, 3200, "85.1% 13.8% 96.9% 17.6%", 1.0, config
        )

        // Step 14: 补完体力后再次出征
        val bmp14 = screenProvider() ?: return
        val c14_1 = matcher.findTemplate(bmp14, "step14_出征_cond1.png", 1260, 2680, "27.7% 88.6% 72.9% 100%", config.threshold) != null
        val c14_2 = if (config.saveStamina) {
            matcher.findTemplate(bmp14, "step14_出征_cond2.jpg", 1260, 2680, "0.8% 9.6% 37.8% 33%", config.threshold) != null
        } else true

        if (c14_1 && c14_2) {
            statusCallback("14 再次出征", loopCount)
            tapPercent(50.5, 95.8, bmp14.width, bmp14.height, config)
            waitSec(1.0, config)
        } else {
            return
        }

        // Step 15 & 16: 判定撞车 & 返回重启
        checkImgAndTapImg(
            "15 判定撞车",
            "step15_判定撞车_cond.png",
            "step15_判定撞车_click.png",
            1260, 2680, "7.9% 53.5% 50.8% 68.8%", 1.0, config
        )
        if (checkImgAndTapImg(
                "16 返回重启",
                "step16_返回重启_cond.png",
                "step16_返回重启_click.png",
                1260, 2680, "0% 90.8% 20% 99.9%", 1.0, config
            )
        ) {
            return
        }

        // Step 17 ~ 21: 伤兵治疗与军团互助
        checkImgAndTapPercent("17 点击治疗", "step17_治疗_cond.png", 1260, 2680, "13.2% 76.4% 26.5% 82.1%", 20.0, 79.1, 1.0, config)
        checkImgAndTapPercent("18 免费治疗", "step18_免费治疗_cond.png", 1260, 2680, "25.3% 72.4% 72.4% 80.5%", 50.6, 76.6, 1.0, config)
        checkImgAndTapPercent("19 超额度治疗", "step19_超额度治疗_cond.png", 1260, 2680, "48.4% 69.7% 96.9% 83.6%", 70.8, 76.9, 0.5, config)
        checkImgAndTapPercent("20 军团互助", "step20_军团互助_cond.png", 1260, 2680, "48.8% 70.5% 95.6% 85.4%", 69.7, 77.1, 0.5, config)
        checkImgAndTapImg(
            "21 退出治疗",
            "step21_退出治疗_cond.png",
            "step21_退出治疗_click.png",
            1260, 2680, "87.1% 17.9% 97.4% 21.8%", 1.0, config
        )
    }
}
