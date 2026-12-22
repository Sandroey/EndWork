# Changelog — v4.3 (Android 2.3.0)

发布日期：2026-12-22

重大交互与影像体验升级：涵盖沉浸 AI 拍摄与步骤级回滚重跑闭环、哈苏风 2D 调色盘滤镜工作台、即梦夜景精修去噪链路重构及动效/渲染缺陷修复。

## 核心更新

### 1. 沉浸 AI 拍摄交互重构与步骤级回滚重跑闭环
- **沉浸 AI 拍摄动效与构图升级（`CameraScreen.kt` / `CameraAiMotion.kt` / `FramingPlan.kt` / `backend/app/agents/framing.py`）**：
  - 重构沉浸 AI 拍摄态交互：引入彩色像素网格处理动效、边缘流光跑马灯与对焦就绪时的快门光环收缩动效；
  - 智能构图切换为云端优先协同规划，提示与缩放指引更自然连贯；
  - 修复开启 AI 时顶栏下落的发光 `AI` 球体被预览框遮挡及 `AnimatedVisibility` 裁剪的问题（`zIndex(10f)` + `clip = false`），确保动画全程位于最顶层。
- **DeepSeek 自动滤镜筛选与微调词生成（`backend/app/routers/ai.py` / `llm.py` / `schemas.py`）**：
  - 新增 `POST /api/ai/recommend-filter` 接口与 `llm.recommend_filter()`，根据画面统计与内容自动匹配最佳滤镜并生成规避画风红线的即梦微调指令（离线/异常时自动降级本地确定性规则）。
- **步骤级任意回滚重跑与延迟云端精修超分（`AgentOrchestrator.kt` / `AgentTools.kt` / `AgentModels.kt` / `AgentCheckpoint.kt`）**：
  - 审片阶段顶部支持展开全部处理步骤芯片与参数选项（切换滤镜、12/32/50/200MP 档位、强度或跳过），通过 `rerunFromStep()` 仅重跑目标步及后续步骤，保留此前成果；
  - 采用延迟云端提交模式：预览期零提前上传，用户确认保存或发布后再执行「原图 + 整合后微调词交即梦精修 → 延迟超分（50/200MP 支持 `exact_target_mp` + `skip_polish` 精确单帧超分防二次精修；32MP 端侧条带超分防 OOM；12MP 还原分辨率）→ 补压水印 → 保存相册 / 可选发布」，默认「仅保存不发布」避免误发。

### 2. 滤镜工作台与哈苏风 2D 调色盘
- **2D 调色盘引擎（`CameraTonePalette.kt` / `CameraTone.kt` / `CameraFilter.kt` / `CameraPrompts.kt`）**：
  - 新增二维调色盘模型（`明暗 tone: -100..100` × `色彩深浅 color: -100..100`），支持中轴磁吸与双击复位，实时合成 `ColorMatrix` 渲染预览，并将调色偏移同步注入端侧出片与即梦云端精修提示词。
- **滤镜工作台 UI 重构与丝滑交互（`CameraTonePaletteSheet.kt` / `CameraScreen.kt`）**：
  - 打开滤镜时顶部工具栏平滑向上收起，预览框上移并切换为**三联侧边露边预览**（左右滑动或点击侧边卡无缝切滤镜），滤镜名称与实时调色坐标置于预览框顶部上方，快门键悬浮于预览框底部；
  - 底部弹出卡片配备左上角关闭、右上角重置、顶部模式条风格 `极轻 / 标准 / 明显` 强度滑块，以及下方 **5 联 1:1 正方形单组件变形调色盘轮播**（`MorphingSquarePalettePad`），实现上下预览框与下方调色盘 1:1 双向跟手同步；
  - 修复切换期间外层 `graphicsLayer` 离屏合成导致中心调色盘左右硬裁切的渲染 BUG（改为原生 `124dp` 排版 + 同层向下缩放），并消除连续快滑时的居中卡顿。

### 3. 即梦夜景精修去噪重构
- **夜景提示词与画风护栏适配（`NightPolish.kt` / `CloudToneMerge.kt` / `CloudCameraFilter.kt` / `ExposureBracketing.kt`）**：
  - 将原易触发 `HTTP 422 style_drift`（饱和度偏移超限）的冷蓝调提示词重构为「即梦夜景精修」，聚焦真实夜景的彩色噪点/色斑消除、暗部纯净度提升与自然克制的饱和度还原；
  - 优化 `CloudToneMerge.kt`（5×5 平滑结构图 + 夜景模式直出即梦去噪洁净图），避免端侧原始高频彩噪在回融时渗回。

### 4. 测试与真机验证
- **自动化测试**：后端 `pytest` **194 passed**；Android JVM 单测 **181 passed**（含新增 `CameraTonePaletteTest` 与更新后的 `RulePlannerTest` / `CameraAiMotionTest`），双端合计 **375 passed, 0 failed**。
- **真机验收（`motorola edge 70` / Android 16）**：
  - 录屏逐帧验证开启 AI 动效全程位于预览框最顶层无遮挡/无裁剪；
  - 录屏逐帧验证滤镜页 5 联调色盘与三联预览双向切换动画流畅、半透明过渡帧四角圆角与轴文字完整无裁切；
  - 实测 Seedream 5.5 夜景精修通过后端 `style_guard` 校验（`sat_delta = 0.038`，无彩斑噪点回渗）。
