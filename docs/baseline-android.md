# 留白 · Android 基线与降幅重试验证

**2026-12-26 · Codex · [联合计划 M0](PHOTOGRAPHY-AGENT-PLAN.md#5-工程工作包)**

C00、C01 已完成 Android 自测，V07 待交叉验证。最关键的反例已在真机上跑通。输入评分为 **80 → 60 → 65** 的三张合成图时，最终工作图仍是进入本步的 80 分图，两个劣化候选均已释放。

| 检查 | 修改前 | 修改后 |
|---|---:|---:|
| Debug 单测，通过 / 总数 | 201 / 201 | 207 / 207 |
| 同一组无快门回归 | 16 / 16 | 16 / 16 |
| 新增图像选择与回收测试 | 未加入 | 7 / 7 |
| 单独运行的取景入口计时 | 1 项，5 轮 | 1 项，5 轮 |

单测两轮均无失败、错误或跳过。真机最终批次为 23 项，加上单独计时共 24 项。没有触发真实快门，没有用云端成片评价效果。

## 1. 版本与环境

- 工作分支为 `codex/m0-android-baseline-retry`。建分支时为 `5d66158`，已有 9 个修改文件和 9 个未跟踪文件。开始改 Android 代码前，这批相机、ML Kit 和计划文件已由另一进程提交为 `a990ac3`，18 条路径见 `preexisting-paths.txt`。以此时的干净工作树作为 C00 基线。
- 基线提交为 `a990ac3ad1d878d1f5e93ba43cfa195e24caa1ee`，树为 `0352578d8190f514702b803c6dd94813f67be9f8`。最终包来自同一提交加本轮 6 个 Kotlin 文件。下表摘要为工作区原始字节的 SHA-256 前 12 位。另改联合计划并新增本文，均待审阅。
- 构建采用 Windows、JDK 21.0.9+10、Gradle 9.4.1、Android SDK 37，Debug 离线构建。`minSdk 28`、`targetSdk 36`，版本 `2.3.0 (14)`。本机 `gradle.properties` 中的应用 ID 为 `com.motorola.camera3`，测试类包名仍是 `com.example.mpfor200`。
- 设备为 motorola edge 70，Android 17 / API 37，arm64-v8a。屏幕 1220 × 2712 px，480 dpi。取景控件 1172 × 1563 px。普通拍照的 ImageCapture 优先请求 4096 × 3072，实际输出分辨率未测。
- 14:18 起记录，USB 供电，电量 49% → 51%，电池温度 25.0 → 26.0 °C。两次计时结束时均为 26.0 °C，未测芯片温度。系统默认连接为已验证的蜂窝网络。相机预览测试将 `ApiClient.offlineCheck` 设为离线并在结束后恢复。未切换系统网络，本轮未做全链路零外发审计。

| 相对基线的源码变化 | 用途 | SHA-256 前缀 |
|---|---|---|
| 修改 [AgentOrchestrator.kt](../project/MPfor200/app/src/main/java/com/example/mpfor200/agent/AgentOrchestrator.kt) | 接入选择结果、快照、状态和耗时 | `E3B4E4C2CC72` |
| 新增 [StepQualityGate.kt](../project/MPfor200/app/src/main/java/com/example/mpfor200/agent/StepQualityGate.kt) | 纯函数判断评分和噪声 | `D91CA4C99538` |
| 新增 [ImageStep.kt](../project/MPfor200/app/src/main/java/com/example/mpfor200/agent/ImageStep.kt) | 保留工作图、执行一次降幅、释放未采用图 | `DF3C299A4C28` |
| 新增 [StepQualityGateTest.kt](../project/MPfor200/app/src/test/java/com/example/mpfor200/agent/StepQualityGateTest.kt) | 6 项判断与阈值测试 | `7705B95B7042` |
| 新增 [ImageStepDeviceTest.kt](../project/MPfor200/app/src/androidTest/java/com/example/mpfor200/agent/ImageStepDeviceTest.kt) | 7 项真机合成图测试 | `9B7DD2321EDA` |
| 新增 [CameraEntryBaselineTest.kt](../project/MPfor200/app/src/androidTest/java/com/example/mpfor200/screens/CameraEntryBaselineTest.kt) | 需显式开启的无快门计时 | `C6CC10657472` |

## 2. C00 取景与入口

[CameraScreen.kt](../project/MPfor200/app/src/main/java/com/example/mpfor200/screens/CameraScreen.kt) 中的实际路径与真机观测如下。`analysis` 表示相机绑定的分析流，不能据此推断所有界面识别功能的开关状态。

1. 直接打开 `CameraActivity`，不传 `capturePreset`。进入 `PHOTO` 并等待后置主摄预览出帧和顶部 AI 按钮可点。普通取景记录为 `id=0, analysis=false, ultraHdr=true`。
2. 点「AI 一键处理」，`toggleAgent` 保存原模式并启动动效。`aiWavePassed` 后进入沉浸界面，切换到 `STANDARD`，开启构图指导并将自动路径重设为 `SINGLE`。观测到 `id=0, analysis=true, ultraHdr=false`。
3. 点「退出 AI 一键处理」，`clearAiSession` 恢复普通取景，观测到 `analysis=false, ultraHdr=true`。绑定记录仅描述本机本次配置。
4. 快门之后仅核查代码。`CapturePlanResolver.resolve` 的 `allowAutoDecision` 取 `isAutoPhotoMode && !aiFocusMode`。进入 Agent 还受 `snapPlan.allowAgent` 和滤镜云端占用限制。普通与 AI 取景的策略差异留给 C03、C04。

**每轮计时，单位为毫秒**

| 轮次 | 基线取景 | 基线进入 AI | 基线退出 AI | 修复后取景 | 修复后进入 AI | 修复后退出 AI |
|---|---:|---:|---:|---:|---:|---:|
| 1 | 1933 | 2174 | 1373 | 1851 | 2106 | 1297 |
| 2 | 1112 | 1967 | 1778 | 996 | 1905 | 989 |
| 3 | 1065 | 1959 | 1252 | 964 | 1846 | 1143 |
| 4 | 1026 | 1984 | 1190 | 966 | 1871 | 968 |
| 5 | 1036 | 1948 | 1081 | 938 | 1912 | 915 |
| **中位数** | **1065** | **1967** | **1252** | **966** | **1905** | **989** |

每批在同一测试进程中重建 Activity 5 次。首轮保留，不作为应用冷启动数据。使用 `elapsedRealtime`，起点分别为启动 Activity 前、执行进入和退出按钮的 Compose 点击动作前。终点同时要求 `PreviewView` 为 `STREAMING` 且目标按钮可见并带点击动作。约每 25 ms 查询一次，两个额外的 650 ms 稳定等待均在计时外。基线只加了测试探针，应用 APK 不变。

首次用无障碍文本查找、第二次遍历无障碍树，均在定位入口时超时。两次无完整样本，保留在 `entry.txt`、`entry2.txt`。改读 Compose 语义树后，两批各 5 轮完整通过。C01 在拍后才执行，这些差值不能归因于 C01，也不能据此推算快门时延或 P95。

**无快门回归**

| 场景 | 实际检查 | 结果 |
|---|---|---|
| [主摄与超广角](../project/MPfor200/app/src/androidTest/java/com/example/mpfor200/screens/CompositionScreenTest.kt) | 变焦盘两次往返，主摄 → 0.5× → 主摄。设备连接记录为 0 → 2 → 0 → 2 → 0 | 通过 |
| [前后摄、人像和更多](../project/MPfor200/app/src/androidTest/java/com/example/mpfor200/screens/vision/VisionDeviceTest.kt) | 后摄拍照 → 前摄拍照 → 前摄人像 → 后摄人像 → 拍照。检查取景恢复、镜头状态和焦段控件。打开更多，核对自动识别、拍摄参数和网格，关闭后仍选中拍照 | 通过，前摄 ID 为 1 |
| 视觉和文档 | 静态测试图与合成输入覆盖条码、文字、标签、人脸、网格、姿态和 PDF。文档扫描只探测启动入口，未扫描真实文档 | 通过 |
| [AI 动效](../project/MPfor200/app/src/androidTest/java/com/example/mpfor200/screens/CameraAiMotionDeviceTest.kt) | 测试界面检查落点、边缘光和恢复，快门回调计数为 0。另在真实取景页面执行上表的进出操作 | 通过 |

## 3. C01 降幅重试

旧条件只要满足「重试分数 ≥ 原分数 − 2」或「重试分数 > 首次分数」就会采用重试图。由 `a990ac3` 提取该布尔表达式单独回放，65 分和高噪声 81 分均被放行。旧条件回放只验证判断表达式。新实现另用 Android 位图和真实 `ImageAnalyzer` 检查最终保留的对象。

**本轮采用的规则**

- 只对 `auto_exposure`、`clahe`、`sharpen`、`denoise` 启用。首次比进入本步时下降超过 4 分，或噪声增量超过 0.015，才从原工作图降幅重跑一次。降噪工具也检查噪声，取消原先首次处理时的例外。
- 重试须同时满足评分不低于本步开始时、噪声增量不超过 0.015。80 → 79 拒绝，80 → 80 在噪声合格时允许。这里采用保守的重试下限，首次评分容差不变。仅约束现有全图评分和噪声，尚未检查人脸、文字等区域损伤。
- 评价缺失、`ImageStats.UNKNOWN`、非法指标、重试失败或没有新图时保留原工作图与统计。拒绝时走 `SKIPPED`，记录原因并对保留图执行快照，清空被拒绝的工具指标。采用时仅传递选中结果的指标。步骤计时包含分析和重试。用户取消继续向上层传递，原图不释放。

| 输入和方法 | 旧条件回放 | 新实现实测 |
|---|---|---|
| V07，80 → 60 → 65 | 接受 65 | 跳过，工作图及统计保持为 80，记录三次评分，释放 60、65 |
| 80 → 60 → 81，无额外噪声 | 接受 81 | 采用 81，释放首次候选与旧工作副本，保留只读原图 |
| 80 → 60 → 81，噪声超限 | 接受 81 | 拒绝 81，原因含噪声，保留 80 |
| 重试返回 1 × 1 图，分析器返回未知 | 未回放 | 拒绝，记录评价不可用，保留 80 |
| 重试取消、跳过、失败、空图、返回原引用，以及缺少基准 | 未回放 | 取消可向上传递，其他情况跳过，保留工作图 |
| 首次合格、无降幅策略的工具 | 未回放 | 不调用重试，按原流程接收新图 |

前三行的分数是构造输入。旧条件使用噪声 0.03 和 0.05 做超限回放。设备测试生成 8 × 8 灰阶条纹，通过横向扰动制造噪声，先断言实际分析分数再调用生产选图函数。测试覆盖选图、统计、返回原因和图像回收，未运行完整的云端规划、快门、写盘与发布流程。后续区域评价和用户盲评按 C05、C06、J03 执行。

## 4. 复现与证据

在 `project/MPfor200` 运行。原始基线使用 `a990ac3` 的应用和测试，先跑 16 项。入口计时需额外加入本文链接的 `CameraEntryBaselineTest.kt`。以下命令对应当前完整工作区。真机需使用同一签名的测试安装、屏幕解锁、已授予相机与精确位置权限，并有前摄和后置超广角。仅在一台测试设备连接时直接使用以下命令，多台设备请明确指定目标。

```powershell
$env:JAVA_HOME = 'H:\Android\jdk21\jdk-21.0.9+10'
$env:GRADLE_USER_HOME = 'H:\Android\gradle-home'
$env:ANDROID_HOME = 'H:\Android\Sdk'
.\gradlew.bat --offline --console=plain :app:testDebugUnitTest --rerun :app:assembleDebug :app:assembleDebugAndroidTest
if ($LASTEXITCODE -ne 0) { throw '构建或单测失败' }

$adb = "$env:ANDROID_HOME\platform-tools\adb.exe"
$runner = 'com.motorola.camera3.test/androidx.test.runner.AndroidJUnitRunner'
& $adb install -r app/build/outputs/apk/debug/app-debug.apk
if ($LASTEXITCODE -ne 0) { throw '应用安装失败' }
& $adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
if ($LASTEXITCODE -ne 0) { throw '测试包安装失败' }
$base = @(
    'com.example.mpfor200.screens.vision.VisionDeviceTest'
    'com.example.mpfor200.imaging.CompositionDeviceTest#onDevicePoseModelRecognizesPersonAndRecommendsFromDetectedJoints'
    'com.example.mpfor200.screens.CameraAiMotionDeviceTest'
    'com.example.mpfor200.screens.CompositionScreenTest#offlineCameraRebindsBothDirections'
)
$cases = ($base + 'com.example.mpfor200.agent.ImageStepDeviceTest') -join ','
& $adb shell am instrument -w -e class $cases -e visionPreview true -e probeScanner true -e livePreview true $runner
& $adb shell am instrument -w -e cameraBaseline true -e class com.example.mpfor200.screens.CameraEntryBaselineTest $runner
& $adb exec-out run-as com.motorola.camera3 cat cache/camera-entry-baseline.csv
```

复核时检查报告中的 23 项和独立的 1 项，以及 CSV 内 5 条有效数据。复跑 C00 原始回归仅将 `$cases` 设为 `$base -join ','`。入口测试未显式开启或权限缺失时会跳过，不计为有效计时。

本机证据位于仓库外的 `H:\MP_down\test-artifacts\photo-agent\m0-android-a990ac3\`。共享仓库只保留测试代码、匿名数值和复现步骤。跨设备可按上表重建输入。

| 内容 | 文件 |
|---|---|
| 提交、原有路径与本轮源码校验 | `snapshot.txt`、`preexisting-paths.txt`、`source-manifest.txt` |
| 设备和网络 | `device-baseline.txt`、`network-check.txt` |
| 基线与最终构建 | `build-base.log`、`build-base-units.log`、`counts-base-units.csv`、`build-final.log`、`counts-final.csv` |
| 安装包 SHA-256 | `apks-base.txt`、`apks-entry3.txt`、`apks-final.txt`、`installed-final.txt`。基线应用摘要以 `E598554D4117` 开头，最终应用以 `E1452CD33A96` 开头，最终安装的应用和测试包与本地构建一致 |
| 无快门回归 | `device-base.txt`、`device-final.txt`、`lenses.txt`、`lenses-final.txt`、`more.png` |
| 入口计时与绑定 | `entry3.txt`、`entry-baseline.csv`、`entry3-lenses.txt`、`entry-final.txt`、`entry-final.csv`、`entry-final-lenses.txt` |
| 旧判据反例与单测 | `Replay.java`、`replay-before.txt`、`build-gate.log`、`counts-gate.csv`。最终 7 项合成图用例见 `device-final.txt` |
