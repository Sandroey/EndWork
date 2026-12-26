# Changelog — v4.4 (Android 2.4.0)

发布日期：2026-12-26

本次版本汇总 v4.3 以来的全栈更新：Dot 摄影助手升级为可流式输出、自动压缩上下文并能调用工具的摄影对话入口，新增端侧离线中文语音输入；相机加入实时取景识别、文档扫描、前置镜头切换与成片标签索引；同步完善返回转场和 Agent 步骤质量门禁。

## 核心更新

### 1. Dot 摄影助手：多轮上下文、工具调用与流式输出
- **服务端摄影助手（`backend/app/services/photo_assistant.py` / `routers/ai.py` / `schemas.py` / `llm.py`）**：
  - `/api/ai/chat` 从单轮回复升级为摄影领域多轮助手：单窗连续对话，消息/字数超过阈值时自动将早期对话压缩为上下文摘要并保留最近窗口，支持客户端回传 `history` 与 `context_summary`。
  - 接入 OpenAI-compatible Function Calling：按需向客户端请求 GPS（`need_client_tool` / `location_attempted`）、工具化真实天文推算（日出/日落/黄金蓝调时刻/月相/日月食与流星雨）、社区附近打卡地（返回真实 `post_id`）、器材参数与价格、App 设置直达。
  - 新增离题护栏、确认/否定语境识别、目的地消歧与白名单动作；服务端返回的动作卡片仅提供手动入口，不能在设备上自动执行。
- **流式接口与 Android 对话（`POST /api/ai/chat/stream` / `DotStream.kt`）**：
  - 服务端以 NDJSON 逐行返回 `status` / `text` / `tool` / `done` / `error`；增量聚合工具调用参数、过滤思考片段，仅在完整完成后写入会话并提交审计记录。
  - Android 聊天/任务双模式重构：Dot 聊天与即梦任务分别持久化；新增记忆横幅、快捷提示、天象/附近机位与动作卡片；离开页面即取消流式请求，断线不把半轮回复写入历史。

### 2. 离线中文语音输入与引导式快捷操作
- **sherpa-onnx 端侧语音识别**：引入 sherpa-onnx 1.12.20 AAR 与 Streaming Zipformer 中文 14M int8 模型，新增 `RECORD_AUDIO` 权限、录音输入条与麦克风按钮；语音在设备本地识别后回填输入框，模型及第三方许可证随仓库分发。
- **AppShortcut / GuidedAction**：对主题切换、署名水印开关、设置、本地地图以及夜景/人像/抓拍等拍摄预置，本机识别到的明确单条指令可进入引导执行并核验结果；服务端或历史消息里的动作卡片只允许手动点击确认。
- **Dot 动效**：新增幽灵 `Ghost`、注视 `GazeHost`、`ThinkingOrb`、`VoiceGlow` 与 AGSL `MosaicImage` 生成/揭示动效，替换旧彩色像素网格；低版本或不支持硬件加速时自动走降级绘制。

### 3. 取景视觉识别、文档扫描与前置镜头
- **实时取景识别（`screens/vision/`）**：基于 ML Kit 的条码、中文文字、人脸与前置人脸网格识别；按拍摄模式、镜头、画幅、变焦和前摄镜像对齐采样及覆盖层坐标，切入后台或切换镜头时释放旧结果。识别结果可查看、复制，网页地址仅允许 http(s) 打开；「更多」面板提供自动识别开关。
- **文档扫描（`DocumentScan.kt`）**：新增独立文档模式，通过 Google Play 服务 ML Kit 文档扫描器支持多页扫描、相册导入、JPEG 保存与 PDF 导出；首次使用由系统按需获取扫描组件。
- **前置镜头与拍摄面板**：补齐前后摄切换、按镜头读取焦段与变焦范围、前置人像焦点坐标镜像；「更多」面板统一收纳拍摄参数和自动识别开关。
- **成片标签索引（`PhotoLabels.kt`）**：成片保存、Ultra HDR 直出及云端滤镜完成后入队本机图像标签索引（SQLite，只保存 URI、标签与置信度，不重写 EXIF）；新增 ML Kit 图像标签等依赖与中英文标签映射。

### 4. 返回转场完善
- `TransitionActivity` 统一全局返回渐进定向模糊与仅控件覆盖转场，保留 AI 页水波纹对称返回；水波纹退场起点按边缘侧滑/返回按钮实际位置计算，修复 `SweepHost` 外部帧与自持帧的回收。

### 5. Agent 步骤质量门禁与降幅重试
- 新增 `StepQualityGate.kt` 与 `ImageStep.kt`：统一以进入本步时的版本为基线评估候选图，缺失/非法统计按不可用处理（fail-closed）。
- 首次候选分数低于处理前超过 4 分或噪声明显上升时仅允许降幅重试一次；重试结果仅在分数不低于处理前且噪声不继续上升时采用，否则保留工作图并释放未采用的候选 Bitmap。
- 修复旧逻辑中“重试 ≥ 原分−2 或 > 首次分”即采用导致 80→60→65、高噪声 81 分图覆盖原图的缺陷；新增 JVM 6 项与真机 7 项回归，详见 `docs/baseline-android.md`。

### 6. 文档与验证
- 新增 `docs/baseline-android.md`、`docs/工作报告/` 七岗位协作记录，更新 `docs/PHOTOGRAPHY-AGENT-PLAN.md`；同步更新根 README 与项目 README 的版本、功能说明、测试徽章和验证记录。
- **自动化测试**：后端 `pytest` **236 passed**；Android JVM 单测 **207 passed**（0 failed / 0 skipped，共 **443 passed**）。
- **构建**：`:app:assembleDebug` 与 `:app:compileDebugAndroidTestKotlin` 通过；真机基线 23 项及 1 项取景入口计时记录见 `docs/baseline-android.md`。
- **发布产物**：`MPfor200-2.4.0-debug.apk`（包名 `com.motorola.camera3`，versionName `2.4.0` / versionCode `15`，500,391,797 bytes，SHA-256 `93B24769387C7EA1F5E441D81543227887D7F428CEFCE6A23FD988C51C5D0D39`）。
