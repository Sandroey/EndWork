# Changelog — v3.9 (Android 1.8.0)

发布日期：2026-12-15（含人像骨骼引导与场景配准增量更新）

## 核心更新

### 1. 端到端 AI 创作闭环、智能配色与图文展签排版
- **AI 修图页完整出片闭环与会话持久化（`AiEditScreen.kt`）**：
  - 成片卡片支持**长按对比原图**（伴随线性马达卡点震动），左上角胶囊实时指示「长按对比原图 / 原图」；
  - 成片下方新增 **保存相册**（复用穿透证书信任链下载原字节并遵循水印开关）、**专业精修**（直达 `PhotoEditorActivity` 并回流为当前基图）、**去发布**（携带成片与 AI 摘要预填发布页）；
  - 新增 `AiSessionStore`，轻量持久化当前选图、服务端地址与最近 20 轮对话/规划，切出页面不丢进度。
- **智能配色推荐算法与调色方案持久化（`ColorGrader.kt` / `GradePresetStore.kt` / `StudioActivity.kt`）**：
  - 新增纯 Kotlin `ColorGrader.recommendSchemes(palette)`，依据画面主体色相自动推演 **电影互补 / 胶片邻近 / 留白通透** 3 套可解释分离色调方案；
  - 新增 `GradePresetStore` 支持自定义 `GradeParams` 命名保存、一键复用与液态玻璃滑动确认删除；
  - 构图分析、色板提取与配色推演全部迁出组合期至 `Dispatchers.Default` 单次采样，消除进页首帧卡顿。
- **多风格文案 + 图文展签组合排版（`PhotoCardComposer.kt` / `CreatePostActivity.kt` / `/api/ai/caption`）**：
  - 文案区支持 **极简留白 / 胶片诗意 / 城市纪实 / 专业参数** 4 种文风芯片与「换一批」（`tone` + `seed` 透传云端与离线确定性模板）；
  - 新增 **展签留白 / 拍立得 / 暗房画廊** 3 套高清图文展签模板，自动合入 EXIF、地点与作者信息，支持实时预览、保存展签成片与一键发布，并在发布页打通「调色盘 · 构图」与「专业精修」双入口。

### 2. 相机实时人像骨骼引导、场景配准与多智能体协同
- **端侧 ML Kit 实时骨骼检测与人像引导（`PreviewPoseDetector.kt` / `PortraitGuide.kt` / `PoseRecommendation.kt` / `PosePlacement.kt`）**：
  - 预览流接入 ML Kit `PoseDetection`（`STREAM_MODE`）提取肩/肘/腕/髋/膝/踝关键点构建 `BodyPose`；
  - 人像模式独立于取景框/变焦控制，围绕主体与候选列表完成动作推荐、姿态放置与可视化叠加（`PoseDrawing.kt` / `PoseReference.kt`）；
  - 新增主体跟踪器（`SubjectTracker.kt`）与改进后的区域追踪（`RegionTracker.kt`）及构图引导（`CompositionGuide.kt` / `FramingPlan.kt`）。
- **背景角点场景配准（`SceneRegistration.kt`）**：
  - 锁定推荐帧时屏蔽人物区域，基于背景角点估计相机平移/旋转/缩放变换（`SceneTransform`）；
  - 人物走动、出画再入画后仍可将目标站位锚定回原物理场景，避免站位推荐反复跳变。
- **云端多 Agent 协同与候选约束（`agents/coordinator.py` / `agents/framing.py` / `routers/agents.py`）**：
  - 支持 `mode="both"` 并发激活取景（Framing）+ 风格（Stylist）+ 姿势（Pose）三路 Agent；
  - 云端姿势建议受限于当前预览帧筛出的候选集合（shortlist），镜像方向由本地关节判定，保证端云协同可控不跳框。

### 3. 端侧 Agent 稳定性、质量反思闭环与全链路审计
- **端侧 `AgentOrchestrator` 防 OOM + 后台回滚 + 最小反思闭环**：
  - 入口按 `maxEdge` 安全降采样防 32MP 位图峰值 OOM；`rollbackToAsync` 迁至后台线程消除主线程掉帧；
  - `ImagePipeline.autoEnhance` 注册为 `AgentTools.OneTapEnhance` 工具，收口孤立代码；
  - 增强步骤加入质量反思自修正：检测到画质分明显回退或噪声突增时，自动回滚并以 50% 降幅重跑一次（仍劣化则自动撤销），在时间线与审计记录中清晰标注。
- **`ai_process_records` 全链路审计贯通（`routers/ai.py` / `routers/agents.py` / `routers/posts.py`）**：
  - 补全画风护栏拦截（`rejected`）与上游异常（`failed` + `error_msg`）审计入库；
  - `/api/agent/compose` 落库 `agent_compose` 审计记录；新增 `POST /api/ai/agent/runs` 回传端侧 Agent 轨迹；
  - 发布作品时自动按 `ai_process_ids` 及图片 URL 回填关联记录的 `post_id`。

### 4. 高算力异步超分、真导向滤波与 EXIF 完整保留
- **50MP / 200MP 异步任务队列与并发闸门**：新增 `POST /api/ai/superres/jobs` 与 `GET /api/ai/superres/jobs/{job_id}`，通过 `Semaphore(1)` 与单工作线程池防止并发 OOM，客户端 1.2s 轮询展示实时阶段与进度百分比。
- **软删除语义修复（`routers/posts.py`）**：软删除作品仅写 `deleted_at`，保留磁盘原图，确保审计可恢复并杜绝缓存缩略图 404。
- **算法与元数据升级（`ToneOps.kt` / `ImageIo.kt` / `PhotoEditorActivity.kt`）**：
  - `ToneOps.denoise` 升级为 O(N) 滑动窗口**自导向滤波（Guided Filter）**，平坦区强降噪、边缘无光晕保持；
  - `ToneOps.autoLevels` 叠加确定性**三角概率分布抖动（TPDF）**消除 8-bit 渐变色带；
  - 新增 `ImageIo.copyExifMetadata`，专业编辑器导出 JPEG 时完整回写机身/镜头/光圈/快门/ISO/焦距/EV/GPS EXIF。

### 5. 120fps 动态柔光背景、全站线性马达触感与实测诊断面板
- **单遍 AGSL 动态流光柔光背景（`DynamicAmbientBackground.kt`）**：1/4 离屏分辨率硬件双线性放大 + 生命周期自动暂停 + 非消费手指滑屏微光晕，全站主要页面丝滑运行。
- **全站三级自适应线性马达触感（`AppHaptics.kt`）**：适配 `Composition` 原语与 `AMPLITUDE_CONTROL` 毫秒级波形（6ms 微震棘轮、四连升调 AI 涟漪、双帘机械快门等）。
- **实验评测与离线降级诊断面板（`PerfTelemetry.kt` / `SettingsActivity.kt`）**：在「设置 → 关于 → 连续点击标题 5 次」隐藏入口中，可实时查看编辑器近 60 帧渲染延迟（`p50 / p95 / p99`）、最近一次 Agent 轨迹，并一键切换 **「模拟断网 / 离线降级」** 验证全链路离线规则兜底。

### 6. 测试验证、E1–E6 评测与工程交付硬化
- **双端 308 例自动化单测全通过**：
  - 后端 `pytest`：**181 passed, 0 failed**；
  - Android JVM 单测（`:app:testDebugUnitTest`）：**127 passed, 0 failed**（含导向滤波、智能配色、规则规划器、人像姿势推荐、场景配准与性能埋点测试）。
- **E1–E6 自动化实验套件（`backend/tools/run_eval_suite.py`）**：一键产出 `backend/eval_results/` 下 6 份 CSV 与汇总表（画风护栏通过/拦截率 100%、多帧融合 PSNR +7.86 dB、核心接口最高 p95 17.33 ms）。
- **工程交付硬化**：锁定高德 SDK 精确版本 `11.3.100_loc11.3.101_sea9.8.1`、移除 `gradle.properties` 残留本机死路径、新增 `backend/Dockerfile` 与 `project/docker-compose.yml` 容器化部署配置。
