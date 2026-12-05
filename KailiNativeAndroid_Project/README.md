# 锦鲤自动凯莉助手 (Android Studio 原生工程)

本工程由自动精灵 `.zjs` 脚本 1:1 转换生成，已内嵌全部 **31 张特征小图**（位于 `app/src/main/assets/templates/`）与 **21 步完整状态机**。

## 一、如何使用 GitHub Actions 在线自动编译 APK（免安装 Android Studio）

1. 在 GitHub 上创建一个新的仓库（Repository，公开或私有均可）。
2. 将本压缩包解压后的所有文件（注意包含隐藏文件夹 `.github/workflows/android-build.yml`）上传并推送到 GitHub 仓库：
   ```bash
   git init
   git add .
   git commit -m "Initial commit: Kaili Auto Helper native Android app"
   git branch -M main
   git remote add origin https://github.com/<你的用户名>/<你的仓库名>.git
   git push -u origin main
   ```
3. 打开 GitHub 仓库顶部的 **Actions** 标签页，等待 `Build Kaili Auto APK` 工作流执行完成（约 2～3 分钟）。
4. 点进构建完成的任务，在页面底部的 **Artifacts** 区域点击下载 **`KailiAutoHelper-APK`**，解压即可获得可直接安装的 `.apk` 文件。

## 二、核心源码结构

* `app/src/main/assets/templates/`：从 `.zjs` 提取出的 31 张模板图片与 `steps_config.json`。
* `ImageMatcher.kt`：纯 Kotlin 二阶段粗精结合图像模板匹配算法（自动按当前手机屏幕宽度与 1260/1440 基准宽度等比缩放）及区域颜色匹配（`#5691cb`）。
* `KailiScriptEngine.kt`：完整的 21 步状态机（包含队列上限判定、凯莉队长头像双条件校验、撞车返回、鸡腿补给、伤兵治疗与军团互助）。
* `ScreenCaptureService.kt`：前台录屏服务（`MediaProjection`）+ 屏幕顶层可拖动悬浮控制窗（实时显示当前步骤与已跑轮数）。
* `AutoClickAccessibilityService.kt`：无障碍手势分发服务（支持 ±5px 随机防检测偏移）。
