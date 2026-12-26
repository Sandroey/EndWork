# 留白 · Negative Space

> 基于**数字图像智能处理**与**智能 Agent**的移动端摄影社区
> Android (Jetpack Compose) · FastAPI · MySQL

![backend tests](https://img.shields.io/badge/backend_tests-236_passed-4ADE80)
![android tests](https://img.shields.io/badge/android_jvm_tests-207_passed-4ADE80)
![android build](https://img.shields.io/badge/assembleDebug-BUILD_SUCCESSFUL-4ADE80)
![version](https://img.shields.io/badge/Release-v4.4_(Android_2.4.0)-00D2FC)

| 项 | 说明 |
|---|---|
| 组成 | `backend/`（FastAPI + Dockerfile）+ `database/`（MySQL DDL）+ `MPfor200/`（Android `2.4.0`）+ `docker-compose.yml` |
| 验证状态 | 后端 `pytest` **236 passed** · Android JVM **207 passed**（共 **443 passed**）· `assembleDebug` 通过 · 真机（motorola edge 70）实测 |
| 评测数据 | `backend/tools/run_eval_suite.py` 一键生成 E1–E6 论文实验 CSV 与 `backend/eval_results/summary.md` |
| 文档 | 仓库顶层 `docs/`（架构、各版本变更清单 `CHANGELOG-v3 ~ v4.4`、评审、截图） |

---

## 1 项目简介

一个摄影社区 App：**拍照 → 智能处理 → 配文案 → 发布 → 在地图上看见彼此的照片**。

两条核心技术主线即课题的两个关键词：

| 主线 | 说明 | 关键代码 |
|---|---|---|
| **数字图像智能处理** | 先**量化**一张图的亮度/对比度/色偏/噪声/清晰度，再**决策**出针对这张图的参数，执行后用同一套指标**验证**效果 | `imaging/ImageAnalyzer.kt`、`imaging/AutoEnhancer.kt` |
| **智能 Agent** | 把「拍摄→修图→滤镜→超分→文案→上传→发布」做成**有状态、可中断、可回滚、可解释**的任务流水线；LLM 只负责规划，执行交给确定性工具 | `agent/AgentOrchestrator.kt`、`agent/AgentTools.kt` |

实现细节见 [`docs/ARCHITECTURE.md`](../docs/ARCHITECTURE.md)，
历次改造清单见 [`docs/CHANGELOG-v3.md`](../docs/CHANGELOG-v3.md)、[`docs/CHANGELOG-v3.1.md`](../docs/CHANGELOG-v3.1.md)、[`docs/CHANGELOG-v3.5.md`](../docs/CHANGELOG-v3.5.md)、[`docs/CHANGELOG-v3.7.md`](../docs/CHANGELOG-v3.7.md)、[`docs/CHANGELOG-v3.8.md`](../docs/CHANGELOG-v3.8.md)、[`docs/CHANGELOG-v3.9.md`](../docs/CHANGELOG-v3.9.md)、[`docs/CHANGELOG-v4.0.md`](../docs/CHANGELOG-v4.0.md)、[`docs/CHANGELOG-v4.1.md`](../docs/CHANGELOG-v4.1.md)、[`docs/CHANGELOG-v4.2.md`](../docs/CHANGELOG-v4.2.md)、[`docs/CHANGELOG-v4.2.1.md`](../docs/CHANGELOG-v4.2.1.md)、[`docs/CHANGELOG-v4.3.md`](../docs/CHANGELOG-v4.3.md)、[`docs/CHANGELOG-v4.4.md`](../docs/CHANGELOG-v4.4.md)。

---

## 2 功能一览

**社区**
- 关注 / 发现 / 本地三条 Feed，瀑布流（骨架屏 + 空态 + 错误重试）
- 卡片内直接点赞，不必进详情
- 作品详情、点赞、收藏、评论、关注作者
- **他人主页**：点作者头像查看统计与全部作品
- **发布作品**：相册选图 → 套风格 → 写文案（可一键 AI）→ 定位 → 发布
- 我的作品 / 我的收藏 / 资料编辑 / 改密码

**拍摄、计算摄影引擎、滤镜工作台与沉浸 AI 拍摄**
- **统一底部滑动模式条与 120× 超长焦变焦**：底部一体化滑动模式条（`RAW · HQ · 两亿超清 · 夜景 · 一瞬闪拍 · [拍照] · 智能构图 · 人像 · 实况`）+ 顶部可变参数胶囊与独立 HDR/画幅开关 + `0.5× ~ 120× (13MM ~ 3120MM)` 对数半圆弧刻度盘（含 6ms 棘轮微震与主焦段磁吸）+ ≥10× 右上角画中画定位雷达
- **哈苏风 2D 调色盘滤镜工作台（v4.3）**：支持 `明暗 × 色彩深浅` 二维调色盘实时 `ColorMatrix` 预览与端云提示词同步；打开滤镜自动隐藏顶栏并切换为**三联侧边露边预览**，底部卡片集成 `极轻 / 标准 / 明显` 模式条与 **5 联 1:1 正方形无裁切单组件变形轮播**，上下预览与下方调色盘 1:1 双向跟手联动
- **沉浸 AI 拍摄与步骤级回滚重跑闭环（v4.3）**：开启 AI 触发顶层发光下落球、彩色像素网格与边缘流光快门收缩 AGSL 动效；接入云端优先智能构图、DeepSeek 自动滤镜筛选（`POST /api/ai/recommend-filter`）与任意步骤芯片回滚/单步换参重跑，确认后按「即梦精修 → 延迟 12/32/50/200MP 超分 → 补压水印 → 保存相册/可选发布」闭环输出
- **取景实时视觉识别与文档扫描（v4.4）**：ML Kit 条码、中文文字、人脸、前置人脸网格实时识别，按画幅/变焦/前摄镜像对齐坐标；独立文档模式支持多页扫描、相册导入、JPEG 保存与 PDF 导出；补齐前置镜头切换与成片本机标签索引
- **Agent 步骤质量门禁与降幅重试（v4.4）**：`StepQualityGate` + `applyImageStep` 以进入本步的版本为基线，缺测/非法统计 fail-closed；仅当降幅重试分数不低于原图且噪声不升才采用，否则保留工作图并释放候选 Bitmap
- **画幅系统（含 XPAN 65:24）**：支持 `4:3 / 65:24 XPAN / 3:2 / 1:1 / 16:9 / FULL` 实时暗幕取景遮罩、无拉伸中心裁切与可选同步保留未裁切原图
- **全套端云计算摄影引擎**：
  - **三层自适应 12.6MP Ultra HDR**：支持硬件 Gainmap HDR 拍摄与独立顶部开关控制；
  - **一瞬闪拍**：单点低延迟抓拍 + 长按快门 ~13 张/秒高速流水线连拍（最多 30 张，松手即停）；
  - **夜景 3s / 10s 端云 v2 + 即梦夜景精修**：3s 全程本地，10s 端云 16-bit Sub-PNG 线性域去彩斑与质检回写，并支持针对低饱和/高彩噪夜景重构的即梦 Seedream 5.5 洁净去噪精修；
  - **人像模拟景深**：ML Kit 人像分割支持等效 `35mm / 50mm / 85mm` 焦段与 `f/1.4 ~ f/8.0` 连续光圈虚化及商业精修；
  - **实况 1080P 硬件视频流**：CameraX `VideoCapture` + 硬件 `MediaCodec` 环形预录，零重编码封装标准 Google Motion Photo；
  - **两亿超清（50MP / 200MP）**：最高优先级模式隔离 + 多帧锐度优选配准融合 + ESPCN 学习型超分 + 即梦 Seedream 5.5 条带频域通透精修（支持 `exact_target_mp` 与 `skip_polish`）
- **实时人像骨骼检测与场景配准**：接入 ML Kit 骨骼点检测（`PreviewPoseDetector`）与背景角点场景配准（`SceneRegistration`），结合候选姿势筛选（`PoseRecommendation`）与云端三 Agent 协同（`mode="both"`），人物进出画面后仍可稳定锚定原物理站位
- 手动参数：快门、ISO、曝光补偿（真正下发到 Camera2 `CaptureRequest`）；GPS 定位 + 逆地理编码打卡

**AI 修图闭环、智能配色与图文展签排版**
- **AI 修图页出片闭环**：自然语言修图 + 画风红线拦截 + 长按对比原图 + 保存相册（遵循水印开关）+ 送专业精修回流 + 一键带图发布 + 最近 20 轮会话轻量持久化
- **智能配色与调色方案持久化**：基于画面色板自动推演 3 套可解释分离色调方案（电影互补 / 胶片邻近 / 留白通透），支持自定义方案命名保存、一键复用与滑动确认删除
- **多风格文案 + 图文展签组合排版**：4 种文风（极简留白 / 胶片诗意 / 城市纪实 / 专业参数）与「换一批」；3 套高清展签模板（展签留白 / 拍立得 / 暗房画廊）自动带入 EXIF、地点与作者，支持实时预览、保存展签图或一键发布

**图片编辑（iPhone 相册风格 + Liquid Glass）**
- 15 项专业参数 + 8 色带 HSL 分色 + 自由裁剪/旋转翻转 + 8 款滤镜与自定义预设
- 拖动滑杆实时预览（StateFlow 合并渲染，约 30ms 一帧，内置纳秒级 `p50/p95/p99` 帧耗时埋点）
- 导出 JPEG 完整回写机身/镜头/光圈/快门/ISO/焦距/EV/GPS EXIF 元数据

**智能处理、Agent 反思与全链路审计**
- `ToneOps` 升级为 O(N) 自导向滤波（Guided Filter）保边降噪 + 确定性三角抖动（TPDF）自动色阶 + USM 锐化 + CLAHE + 径向暗角 + 直方图匹配
- 端侧 `AgentOrchestrator`（15 个工具，含 `one_tap_enhance`）：入口防 32MP OOM 降采样、后台线程异步回滚、最小质量反思自修正闭环（画质劣化自动降幅重跑或撤销）
- 全链路审计（`ai_process_records`）：完整记录成功、护栏拦截（`rejected`）、异常（`failed`）、多 Agent 协同（`agent_compose`）与端侧运行轨迹（`/api/ai/agent/runs`），发帖自动回填 `post_id`
- **视觉、触感与离线诊断**：全套 Liquid Glass UI 交互、120fps 单遍 AGSL 动态柔光背景、三级自适应线性马达触感引擎；「设置 → 关于 → 连续点击标题 5 次」打开实验评测诊断与「模拟断网 / 离线降级」开关

**社区互动**
- 点赞 / 收藏（含实时收藏数 `favorite_count`）/ 评论全部走接口并落库，服务端返回值为唯一数据源
- 详情页操作后列表卡片实时同步（进程内广播，无需重新拉列表）；操作图标固定槽宽与 `tnum` 等宽数字防抖动
- 首页分页加载（12 条/页，滑到底自动续拉，底部三态提示）
- 图片缩略图优先：仅当前页拉原图，其余用 720px 缩略图
- **串文风格帖子详情页**：多图并排露边流、查看动态与 EXIF 参数面板、评论长按菜单（复制 / 回复 / 举报）、纸飞机系统分享、底部持续上滑震动返回首页
- **城市优先地区搜索**：搜索页支持「综合 / 用户 / 地点」与联想/相关搜索，搜地区时顶部优先对应城市、下方展示包含字段的地名，支持按城市精准筛选作品

**定位与地图**
- 发帖自动定位并写入经纬度，界面上显示地址与精度
- 逆地理编码优先高德（街道级），失败退回系统 Geocoder
- WGS-84 → GCJ-02 坐标转换，点位不偏移
- 本地地图进入即定位到所在区，支持定位复位与按作品跳转

**智能处理**
- 分析：亮度直方图、对比度、色偏、Laplacian 清晰度、噪声估计
- 自适应：自动色阶、白平衡、曝光 γ 校正、S 曲线反差、CLAHE 局部对比度
- 真 USM 锐化、保边降噪、径向暗角、确定性胶片颗粒
- 直方图匹配风格迁移（CDF matching）
- 2× 超分（Lanczos3 + 补偿锐化 + 降噪）

**Agent**
- 状态机：`IDLE → RUNNING → AWAITING_CONFIRM → PUBLISHING → DONE / FAILED / CANCELLED`
- 14 个工具，逐步计时 + 指标变化 + 中文解释
- 规划器：后端 LLM 优先，失败自动降级到本地规则引擎
- 人在回路：处理完停在确认点，不自动发布（除非用户显式开启）
- 时间线 UI：每步耗时、前后对比图、可换文案、可重试、可取消

**Dot 摄影助手**
- 单窗多轮连续对话与自动上下文压缩；按需 GPS、Function Calling 工具、真实天象推算、附近机位、器材问答与 App 设置直达；`/api/ai/chat/stream` NDJSON 流式输出，未配置模型时自动降级本地规则
- Android 聊天/任务双模式、独立会话持久化、流式回复、离线中文语音输入（sherpa-onnx Streaming Zipformer）；主题/水印/设置/地图/拍摄预置的引导式快捷操作，以及幽灵、注视与 AGSL 马赛克动效

**地图**
- 高德 3D 地图，按**当前可视区域**增量拉取点位（拖动地图即加载新点）
- 点位卡片、点击跳转

---

## 3 技术栈

| 层 | 选型 |
|---|---|
| 客户端 | Kotlin · Jetpack Compose · Material3 · CameraX 1.5.3 + Camera2Interop · ML Kit（人像分割/骨骼/条码/中文 OCR/人脸网格/标签/文档扫描）· sherpa-onnx 1.12.20 离线中文语音 · 高德 3D 地图 |
| 网络 | Retrofit 2.9 + Moshi + OkHttp（含统一鉴权拦截器） |
| 服务端 | Python 3.12 · FastAPI · SQLAlchemy 2.0 · MySQL 8 · JWT(HS256) + bcrypt |
| 图像算法 | 端侧纯算法 + AGSL `RuntimeShader`；云端 OpenCV 4.11（多帧配准融合/16-bit RAW 夜景/ESPCN）+ Pillow |
| 大模型 | DeepSeek / 视觉模型（规划与滤镜筛选）+ 火山方舟即梦 Seedream 5.5（图像精修），支持任意 OpenAI 兼容端点且可缺省降级 |
| 构建 | Gradle 9.4.1 · AGP 9.2.1 · compileSdk 37 · minSdk 28 · JDK 17+（实测 21） |

---

## 4 仓库结构

```
D:\EndWork\                    工作区根（本仓库根，文档在 ../docs）
├── docs/                       文档、设计说明、截图、品牌资产
│   ├── ARCHITECTURE.md           架构与算法说明
│   ├── CHANGELOG-v3.md           v2 → v3 改造清单
│   ├── CHANGELOG-v3.1.md         v3 → v3.2 改造清单
│   ├── *评审与改进方案.md
│   ├── *工程化整改方案.md
│   ├── images/                   开发期与验收截图
│   └── screenshots/lab/          液态玻璃迭代实验截图
│
└── project/                    本目录：后端 + 数据库 + Android
    ├── backend/                FastAPI 后端
    │   ├── app/
    │   │   ├── main.py           入口：路由挂载、静态目录、CORS、/healthz
    │   │   ├── config.py         全部配置集中读取自 .env
    │   │   ├── models.py         ORM（须与 database/schema.sql 对齐）
    │   │   ├── schemas.py        Pydantic 请求/响应
    │   │   ├── auth.py           JWT 签发校验 + bcrypt
    │   │   ├── services/
    │   │   │   ├── images.py       Pillow：EXIF 纠正、缩略图、落盘
    │   │   │   ├── places.py       中国城市识别、GPS 紧半径归属与地区排序
    │   │   │   ├── post_service.py 批量计数（点赞/评论/收藏），消灭 N+1
    │   │   │   └── llm.py          大模型接入 + 确定性本地兜底
    │   │   └── routers/          auth · users · posts · search · upload · ai · agents
    │   ├── static/uploads/       上传落盘目录（运行时生成）
    │   └── tests/                pytest（236 用例）
    │
    ├── database/
    │   ├── schema.sql            ★ 数据库结构的唯一真相
    │   ├── seed.sql              示例数据
    │   └── migrate_v3.py         v2 → v3 幂等迁移
    │
    ├── MPfor200/               Android 工程
    │   ├── app/src/main/java/com/example/mpfor200/
    │   │   ├── imaging/          ★ 数字图像智能处理
    │   │   │   ├── ImageAnalyzer.kt    分析：直方图/对比度/色偏/噪声/清晰度
    │   │   │   ├── ImageStats.kt       指标模型 + 质量分 + 中文诊断
    │   │   │   ├── AutoEnhancer.kt     ★ 决策层：分析 → 参数 → 执行
    │   │   │   ├── ToneOps.kt          像素算子：色阶/白平衡/CLAHE/USM/降噪/暗角
    │   │   │   ├── FilterProcessor.kt  8 种影调矩阵（枚举驱动 + 强度）
    │   │   │   ├── HistogramMatcher.kt CDF 直方图匹配
    │   │   │   ├── Upscaler.kt         Lanczos3 超分 + 深度超分接入点
    │   │   │   ├── ImageQuality.kt     PSNR / SSIM / 前后对比
    │   │   │   ├── ImageIo.kt          降采样解码 / 方向纠正 / 压缩 / 落盘
    │   │   │   ├── PhotoStyle.kt       风格枚举（替代魔法数字）
    │   │   │   └── ImagePipeline.kt    四段式门面（当前未被调用，保留作整合入口）
    │   │   ├── agent/            ★ 智能 Agent
    │   │   │   ├── AgentModels.kt      状态机 + 可观测数据契约
    │   │   │   ├── AgentTool.kt        工具协议 + 执行上下文
    │   │   │   ├── AgentTools.kt       14 个工具实现
    │   │   │   ├── RulePlanner.kt      规则规划器（LLM 兜底 + 计划安全过滤）
    │   │   │   ├── AgentOrchestrator.kt★ 规划 → 执行 → 校验 → 反思 编排
    │   │   │   └── AgentTimeline.kt    时间线 UI
    │   │   ├── screens/         Feed / Camera / Detail / Profile / CreatePost / UserProfile
    │   │   ├── server/ApiService.kt    Retrofit + 鉴权拦截器
    │   │   ├── ui/
    │   │   │   ├── theme/Design.kt     ★ 设计令牌（间距/圆角/动效/透明度/字号/颜色）
    │   │   │   └── components/           AppTopBar / EmptyState / ErrorState / 骨架屏
    │   │   └── tools/           会话状态、设置持久化、定位
    │   └── core/                液态玻璃视觉库（第三方，见 §8）
    │
    └── tools/gradle-fix.ps1     Gradle wrapper 缓存地址修复脚本
```

---

## 5 快速开始

### 5.1 环境要求

| 组件 | 版本 |
|---|---|
| JDK | 17+（实测 21） |
| Android Studio | 支持 AGP 9.x / compileSdk 37 |
| Python | 3.10+（实测 3.12） |
| MySQL | 8.0+ |

### 5.2 后端

```bash
cd backend

# 1) 依赖
python -m venv .venv
.venv\Scripts\activate          # Windows
# source .venv/bin/activate     # macOS / Linux
pip install -r requirements.txt
# 需要跑测试时用开发依赖（会一并装上运行时依赖）
# pip install -r requirements-dev.txt

# 2) 配置
copy .env.example .env          # Windows
# cp .env.example .env          # macOS / Linux
# 至少确认三项：DB_PASSWORD、JWT_SECRET、PUBLIC_BASE_URL

# 3) 建库（二选一）
#    a. 全新安装：schema.sql（唯一真相）+ 示例数据
mysql -u root -p < ../database/schema.sql
mysql -u root -p < ../database/seed.sql
#    b. 已有 v2 数据库：跑幂等迁移
python ../database/migrate_v3.py --dry-run
python ../database/migrate_v3.py

# 4) 启动
python -m uvicorn app.main:app --host 0.0.0.0 --port 8000 --reload
```

打开 <http://127.0.0.1:8000/docs> 查看交互式 API 文档，<http://127.0.0.1:8000/healthz> 检查数据库连通性。

> `PUBLIC_BASE_URL` 必须设置，否则接口返回 `/static/uploads/xxx.jpg` 相对路径，真机加载不出图。
> 填电脑在局域网中的地址，例如 `http://192.168.1.10:8000`。

### 5.3 Android

```bash
cd MPfor200

# 后端地址通过 Gradle 属性注入，不要改代码
./gradlew assembleDebug -PapiBaseUrl=http://192.168.1.10:8000/
```

模拟器访问宿主机用默认的 `http://10.0.2.2:8000/`，无需配置。

> 首次用 Android Studio 打开工程时会自动生成 `local.properties`；手工配置可参考
> `MPfor200/local.properties.example`。

> ⚠️ **真机调试必须先确认 `gradle.properties` 里的 `apiBaseUrl`**。
> 仓库里当前写的是 `http://127.0.0.1:8000/`，该地址在手机上指向手机自身，
> 会导致所有接口失败、列表一直转圈。改成电脑的局域网 IP，或注释掉这一行使用
> `build.gradle.kts` 里的默认值。

**高德地图 Key**：`app/src/main/AndroidManifest.xml` 中的 `com.amap.api.v2.apikey`，
需在高德控制台创建应用（平台选 `Android`、包名 `com.example.mpfor200`、填入你的签名 SHA1）。

### 5.4 测试

```bash
cd backend
pip install -r requirements-dev.txt   # 首次或依赖变更后
pytest -v                             # 也可 cd .. 后在 project/ 下直接 pytest
```

- 自动创建 `mpfor200_pytest` 测试库，不会污染正式库
- 236 个用例覆盖认证 / 作品 / 社交 / 搜索与城市归属 / 上传 / 地图视口 / 审核 / AI（含 Dot 助手流式对话与工具调用）/ 滤镜推荐 / 多帧超分 / 16-bit RAW 夜景 / Agent
- 大模型未配置时全部走本地规则，**断网也能全绿**

---

## 6 关键设计取舍

**为什么把「智能」拆成分析 → 决策 → 执行 → 评估四段？**
只有这样「智能」才可验证。固定滤镜对夜景和雪景做同样的事，而分析后的决策会对夜景提亮降噪、对雪景压曝光；评估段用同一套指标证明处理确实变好，或解释为什么像素指标下降但观感变好。

**为什么 LLM 只做规划，不做执行？**
图像处理必须可复现 —— 实验要能重复。因此**决策层容错**（LLM 挂了有规则）、**执行层确定**（同样输入必然同样输出）。这也是任务型 Agent 的通行做法。

**为什么默认不自动发布？**
自动发布会把不合适的图发出去。处理完停在 `AWAITING_CONFIRM`，让用户看到前后对比再点「就这么发」，即 Human-in-the-loop，比全自动更可信。

**为什么本地必有一份确定性兜底？**
断网、欠费、超时都是真实风险。`llm.py` 的云端调用全部包在 `LlmUnavailable` 里，失败即降级到本地规则；本地文案用 `blake2b` 做确定性哈希（旧的 `hash(str)` 受 `PYTHONHASHSEED` 影响，同一张图每次重启文案都会变）。

---

## 7 常见问题

### 7.1 真机看不到图片 / 列表一直转圈

两处配置，缺一不可：

1. 后端 `.env` 的 `PUBLIC_BASE_URL` 填局域网 IP（不能是 `localhost`）；
2. 客户端 `gradle.properties` 的 `apiBaseUrl` 填同一个 IP。

### 7.2 `Could not install Gradle distribution from 'https://services.gradle.org/...'`

国内直连 `services.gradle.org` 基本必超时。本工程已把 `distributionUrl` 指向腾讯云镜像
（`gradle-9.4.1-bin.zip`）并把 `networkTimeout` 调到 120 秒。

> 若报错地址是 `services.gradle.org`，说明你打开的是另一份拷贝 —— 先确认
> `gradle/wrapper/gradle-wrapper.properties` 里的地址是不是镜像。

关键机制：Wrapper 缓存目录为 `%USERPROFILE%\.gradle\wrapper\dists\<发行包名>\<MD5(地址) 的 36 进制>\`，
**缓存命中与下载地址强绑定** —— 版本号相同但地址不同，会当作全新下载重来。

```powershell
# 一键修复（先只读预览；确认后加 -Apply 写入，原件备份为 .bak）
powershell -ExecutionPolicy Bypass -File tools\gradle-fix.ps1 -Root D:\你的工程目录
powershell -ExecutionPolicy Bypass -File tools\gradle-fix.ps1 -Root D:\你的工程目录 -Apply
```

离线方案：本机已下过某版本时，让 Android Studio 直接用它 ——
`Settings → Build, Execution, Deployment → Build Tools → Gradle` →
`Use Gradle from: Specified location`，指向已解压目录，例如
`C:\Users\<你>\.gradle\wrapper\dists\gradle-9.4.1-bin\<hash>\gradle-9.4.1`。

### 7.3 依赖下载慢

`settings.gradle.kts` 已把阿里云 / 腾讯云镜像排在 `google()`、`mavenCentral()` 之前。
若仍慢，检查是否被 VPN 或公司代理改写了 DNS。

### 7.4 JDK 版本报错（要求下载 JDK 25）

Android Studio 的 Sync 有时会重写 `gradle/gradle-daemon-jvm.properties` 的
`toolchainVersion`。本工程已在 `gradle.properties` 关闭自动下载并指定本机 JDK 路径。
若再次报 JDK 下载失败，把该文件里的 `toolchainVersion` 改回 `21`。

---

## 8 已知限制与后续工作

| 项 | 说明 |
|---|---|
| 超分只有经典算法 | `Upscaler.UpscaleBackend` 已留好接口，接 TFLite ESPCN 即可替换；模型文件不在仓库里 |
| 地图标记为统一色标 | 缩略图 Marker 需异步加载 + 圆形裁切（代码留 TODO）；点位密集时未聚合 |
| 无 Room 缓存 | Feed 每次进入都拉网络；发布未做失败重排队 |
| 无草稿箱 | 发帖页退出后已选图片与文案不保留 |
| 无 ViewModel | 状态在 Compose `remember` + 全局单例里，重构到 MVVM 是下一步 |
| 只做深色主题 | 设计令牌已抽好，但多数页面仍按深色硬编码 |
| 高德依赖用 `latest.integration` | 构建不可复现，需锁定版本号 |
| 单测只覆盖后端 | `imaging` / `agent` 已写成纯函数/可注入结构，补 JVM 单测成本很低 |
| `ImagePipeline.kt` 未被调用 | 四段式整合入口，保留作后续接线点；当前实跑路径为 `AgentTools` + `RulePlanner` |
| `MPfor200/core` 为第三方库 | LiquidGlass 视觉库随工程内嵌，二次分发前需确认其许可证 |

---

## 9 参考

- CameraX 手动控制：<https://developer.android.com/media/camera/camerax>
- CLAHE 原始论文：Zuiderveld, *Contrast Limited Adaptive Histogram Equalization*, 1994
- 直方图匹配：Gonzalez & Woods, *Digital Image Processing*, Ch.3
- 任务型 Agent 与人在回路：Human-in-the-loop / Tool-augmented LLM Agent 相关综述
