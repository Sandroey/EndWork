# 留白 · Negative Space

> 基于**数字图像智能处理**与**智能 Agent**的移动端摄影社区
> Android (Jetpack Compose) + FastAPI + MySQL

[![tests](https://img.shields.io/badge/backend_tests-33_passed-4ADE80)]()
[![api](https://img.shields.io/badge/API-v3.0.0-00D2FC)]()

---

## 1. 这个项目在做什么

一个摄影社区 App：用户拍照 → 智能处理 → 配文案 → 发布 → 在地图上看见彼此的照片。

两条核心技术主线（也是课题的核心）：

| 主线 | 一句话说明 | 关键代码 |
|---|---|---|
| **数字图像智能处理** | 先**量化**一张图的亮度/对比度/色偏/噪声/清晰度，再**决策**出一组针对这张图的参数，执行后再用同一套指标**验证**效果 | `imaging/ImageAnalyzer.kt`、`imaging/AutoEnhancer.kt` |
| **智能 Agent** | 把"拍摄→修图→滤镜→超分→文案→上传→发布"做成一条**有状态、可中断、可回滚、可解释**的任务流水线，LLM 只负责规划，执行交给确定性工具 | `agent/AgentOrchestrator.kt`、`agent/AgentTools.kt` |

这两条主线的实现细节见 [../docs/ARCHITECTURE.md](../docs/ARCHITECTURE.md)，
两次改造的完整清单见 [../docs/CHANGELOG-v3.md](../docs/CHANGELOG-v3.md) 与
[../docs/CHANGELOG-v3.1.md](../docs/CHANGELOG-v3.1.md)。

---

## 2. 功能一览

**社区**
- 关注 / 发现 / 本地三条 Feed，瀑布流（骨架屏 + 空态 + 错误重试）
- 卡片内直接点赞，不用进详情
- 作品详情、点赞、收藏、评论、关注作者
- **他人主页**：点作者头像即可看他的统计与全部作品
- **发布作品**：相册选图 → 套风格 → 写文案（可一键 AI）→ 定位 → 发布
- 我的作品 / 我的收藏 / 资料编辑 / 改密码

**拍摄**
- 手动参数：快门、ISO、曝光补偿（真正下发到 Camera2 `CaptureRequest`）
- 8 种影调滤镜 + 强度调节
- 硬件变焦 + 数字裁切混合变焦
- 构图辅助：三分法 / 黄金分割 / 对角线 / 中心 / 水平仪
- GPS 定位 + 逆地理编码打卡

**智能处理**
- 图像分析：亮度直方图、对比度、色偏、Laplacian 清晰度、噪声估计
- 自适应：自动色阶、白平衡、曝光 γ 校正、S 曲线反差、CLAHE 局部对比度
- 真 USM 锐化、保边降噪、径向暗角、确定性胶片颗粒
- 直方图匹配风格迁移（CDF matching）
- 2× 超分（Lanczos3 + 补偿锐化 + 降噪）

**Agent**
- 状态机：`IDLE → RUNNING → AWAITING_CONFIRM → PUBLISHING → DONE / FAILED / CANCELLED`
- 14 个工具，逐步计时 + 指标变化 + 中文解释
- 规划器：后端 LLM 优先，失败自动降级到本地规则引擎
- 人在回路：处理完停下等用户确认，不自动发布（除非用户显式开启）
- 时间线 UI：每步耗时、处理前后对比图、可换文案、可重试、可取消

**AI 助手**
- 首页悬浮面板：可输入、有消息流、4 个快捷指令、键盘发送
- 后端走大模型，未配置时自动降级为本地规则

**地图**
- 高德 3D 地图，按**当前可视区域**增量拉取点位（拖动地图就会加载新点）
- 点位卡片、点击跳转

---

## 3. 快速开始

### 3.1 环境要求

| 组件 | 版本 |
|---|---|
| JDK | 17+ |
| Android Studio | 支持 AGP 9.x / compileSdk 37 |
| Python | 3.10+（开发用 3.12） |
| MySQL | 8.0+ |

### 3.2 后端

```bash
cd backend

# 1) 依赖
python -m venv .venv
# Windows
.venv\Scripts\activate
# macOS / Linux
source .venv/bin/activate

pip install -r requirements.txt

# 2) 配置
copy .env.example .env        # Windows
# cp .env.example .env        # macOS / Linux
# 至少确认 DB_PASSWORD 和 PUBLIC_BASE_URL

# 3) 建库（二选一）
#    a. 全新安装：执行 schema.sql（唯一真相）+ 示例数据
mysql -u root -p < ../database/schema.sql
mysql -u root -p < ../database/seed.sql
#    b. 已有 v2 数据库：跑幂等迁移脚本
python ../database/migrate_v3.py --dry-run   # 先看看会改什么
python ../database/migrate_v3.py

# 4) 启动
python -m uvicorn app.main:app --host 0.0.0.0 --port 8000 --reload
```

打开 <http://127.0.0.1:8000/docs> 看交互式 API 文档。

> **`PUBLIC_BASE_URL` 必须设置**，否则接口返回的是 `/static/uploads/xxx.jpg` 相对路径，
> 真机上会加载不出图。填你电脑在局域网里的地址，例如 `http://192.168.1.10:8000`。

### 3.3 Android

```bash
cd MPfor200

# 后端地址通过 Gradle 属性注入，不要改代码
# 方式一：命令行
./gradlew assembleDebug -PapiBaseUrl=http://192.168.1.10:8000/

# 方式二：写进 gradle.properties（推荐，一次配好）
echo apiBaseUrl=http://192.168.1.10:8000/ >> gradle.properties
```

> 模拟器访问宿主机用默认的 `http://10.0.2.2:8000/`，无需配置。
> 真机需要和电脑在同一局域网，并把电脑的局域网 IP 填到 `apiBaseUrl`。

**高德地图 Key**：在 `app/src/main/AndroidManifest.xml` 的
`com.amap.api.v2.apikey` 里替换成你自己的 Key（需要包含
`Android平台` 且包名填 `com.example.mpfor200`，SHA1 填你的签名）。

### 3.4 测试

```bash
cd backend
pytest tests -v
```

- 会自动建一个 `mpfor200_pytest` 测试库（不会碰你的正式库）
- 33 个用例覆盖认证 / 作品 / 社交 / 上传 / 地图视口 / AI / Agent
- 大模型未配置时全部走本地规则，**断网也能全绿**

---

## 4. 目录结构

```
200MP/
├── backend/                    # FastAPI 后端
│   ├── app/
│   │   ├── main.py             # 入口：路由挂载、静态目录、CORS、健康检查
│   │   ├── config.py           # 全部配置集中在 .env
│   │   ├── models.py           # ORM（必须与 database/schema.sql 对齐）
│   │   ├── schemas.py          # Pydantic 请求/响应
│   │   ├── auth.py             # JWT + bcrypt
│   │   ├── services/
│   │   │   ├── images.py       # Pillow：EXIF 纠正、缩略图、落盘
│   │   │   ├── post_service.py # 批量计数，消灭 N+1
│   │   │   └── llm.py          # 大模型接入 + 确定性本地兜底
│   │   └── routers/
│   │       ├── auth.py  users.py  posts.py
│   │       ├── upload.py       # ★ 图片上传（v3 新增）
│   │       └── ai.py           # 文案 / 对话 / 规划 / 增强
│   ├── static/uploads/         # 上传的图片（运行时生成）
│   └── tests/                  # pytest
│
├── database/
│   ├── schema.sql              # ★ 数据库结构的唯一真相
│   ├── seed.sql                # 示例数据
│   └── migrate_v3.py           # v2 -> v3 幂等迁移
│
├── MPfor200/                   # Android 工程
│   ├── app/src/main/java/com/example/mpfor200/
│   │   ├── imaging/            # ★ 数字图像智能处理
│   │   │   ├── ImageAnalyzer.kt     # 分析：直方图/对比度/色偏/噪声/清晰度
│   │   │   ├── ImageStats.kt        # 指标模型 + 质量分 + 中文诊断
│   │   │   ├── AutoEnhancer.kt      # ★ 决策层：分析 -> 参数 -> 执行
│   │   │   ├── ToneOps.kt           # 像素算子：色阶/白平衡/CLAHE/USM/降噪/暗角
│   │   │   ├── FilterProcessor.kt   # 8 种影调矩阵（枚举驱动 + 强度）
│   │   │   ├── HistogramMatcher.kt  # ★ CDF 直方图匹配
│   │   │   ├── Upscaler.kt          # ★ Lanczos3 超分 + 深度超分接入点
│   │   │   ├── ImageQuality.kt      # PSNR / SSIM / 前后对比
│   │   │   ├── ImageIo.kt           # 降采样解码 / 方向纠正 / 压缩 / 落盘
│   │   │   ├── ImagePipeline.kt     # 门面：分析->决策->处理->评估
│   │   │   └── PhotoStyle.kt        # 风格枚举（替代魔法数字）
│   │   ├── agent/              # ★ 智能 Agent
│   │   │   ├── AgentModels.kt       # 状态机 + 可观测数据契约
│   │   │   ├── AgentTool.kt         # 工具协议 + 执行上下文
│   │   │   ├── AgentTools.kt        # 14 个工具实现
│   │   │   ├── RulePlanner.kt       # 规则规划器（LLM 兜底 + 安全过滤）
│   │   │   ├── AgentOrchestrator.kt # ★ 规划->执行->校验->反思 编排
│   │   │   └── AgentTimeline.kt     # ★ 时间线 UI
│   │   ├── screens/            # Feed / Camera / Detail / Profile / CreatePost / UserProfile
│   │   ├── server/ApiService.kt     # Retrofit + 鉴权拦截器
│   │   ├── ui/
│   │   │   ├── theme/Design.kt      # ★ 设计令牌（间距/圆角/动效/透明度/字号/颜色）
│   │   │   └── components/          # ★ AppTopBar / EmptyState / ErrorState / 骨架屏
│   │   └── tools/              # 会话状态、设置持久化、定位
│   └── core/                   # 液态玻璃视觉库
│
└── (文档在仓库顶层 docs/)

仓库结构：
    graduation-project/
    ├── docs/                   文档与图片（架构、变更清单、评审、截图）
    └── project/                本目录：后端 + 数据库 + Android
```

---

## 5. 关键设计取舍

**为什么把"智能"拆成「分析 → 决策 → 执行 → 评估」四段？**
因为只有这样，"智能"才是可验证的。固定滤镜对夜景和雪景做同样的事，
而分析后的决策会对夜景提亮降噪、对雪景压曝光。评估段用同一套指标证明
处理确实变好了（或解释为什么像素指标下降但观感变好）。

**为什么 LLM 只做规划，不做执行？**
图像处理必须可复现 —— 论文实验要能重复。所以：**决策层容错（LLM 挂了有规则），
执行层确定（同样输入必然同样输出）**。这也是任务型 Agent 的通行做法。

**为什么默认不自动发布？**
自动发布会把不合适的图发出去。处理完停在 `AWAITING_CONFIRM`，
让用户看到前后对比后点「就这么发」，这是 Human-in-the-loop（人在回路），
比"全自动"更可信，也更容易讲。

**为什么本地必有一份确定性兜底？**
答辩现场断网、API 欠费、模型超时都是真实风险。`llm.py` 里所有云端调用
都包在 `runCatching` / `LlmUnavailable` 里，失败即降级到本地规则，
且本地文案用 `blake2b` 做确定性哈希（旧的 `hash(str)` 受 `PYTHONHASHSEED`
影响，同一张图每次重启文案都变）。

---

## 6. 常见问题

### 6.1 `Could not install Gradle distribution from 'https://services.gradle.org/...'`

国内直连 `services.gradle.org` 基本必超时。这个工程已经把 `distributionUrl` 指向腾讯云镜像
（`gradle-9.4.1-bin.zip`），并把 `networkTimeout` 调到 120 秒。

**如果你看到的是 `services.gradle.org`，说明你打开的是另一个工程/另一份拷贝。** 先确认
`gradle/wrapper/gradle-wrapper.properties` 里的地址是不是镜像。

关键机制：Gradle Wrapper 的缓存目录是
`%USERPROFILE%\.gradle\wrapper\dists\<发行包名>\<MD5(下载地址) 的 36 进制>\`。
**缓存命中与下载地址强绑定** —— 版本号一样但地址不同，就会被当成全新下载重来一遍。

三种解法，按省事程度排序：

```powershell
# 方法 A：一键修复（只读预览）
powershell -ExecutionPolicy Bypass -File tools\gradle-fix.ps1 -Root D:\你的工程目录

# 确认无误后真正写入（原文件会备份成 .bak）
powershell -ExecutionPolicy Bypass -File tools\gradle-fix.ps1 -Root D:\你的工程目录 -Apply
```

**方法 B（完全离线）**：如果本机已经下过某个版本，直接让 Android Studio 用它，
不经过 wrapper：`Settings → Build, Execution, Deployment → Build Tools → Gradle`
→ `Use Gradle from:` 选 **Specified location**，指向本机已解压的目录，例如
`C:\Users\<你>\.gradle\wrapper\dists\gradle-9.4.1-bin\<hash>\gradle-9.4.1`。

**方法 C（手动放包）**：浏览器开
`https://mirrors.cloud.tencent.com/gradle/gradle-9.4.1-bin.zip` 下载，
放到脚本提示的缓存目录里（`...\gradle-9.4.1-bin\<hash>\`），再放一个同名的 `.ok` 空文件。

> 脚本自带 `-SelfTest`，用两个真实缓存目录的哈希校验算法实现：
> `powershell -ExecutionPolicy Bypass -File tools\gradle-fix.ps1 -SelfTest`

### 6.2 依赖下载慢

`settings.gradle.kts` 已经把阿里云 / 腾讯云镜像排在 `google()`、`mavenCentral()` 前面。
如果仍然慢，检查是不是被 VPN 或公司代理改写了 DNS。

### 6.3 真机看不到图片

后端 `.env` 里的 `PUBLIC_BASE_URL` 没填。它必须是手机能访问到的地址，
例如 `http://192.168.1.10:8000`（不是 `localhost`），否则接口返回的是相对路径。

---

## 7. 已知限制 / 后续工作

| 项 | 说明 |
|---|---|
| 超分只有经典算法 | `Upscaler.UpscaleBackend` 已留好接口，接 TFLite ESPCN 即可替换，模型文件不在仓库里 |
| 地图标记是统一色标 | 缩略图 Marker 需要异步加载 + 圆形裁切，代码里留了 TODO；点位密集时未做聚合 |
| 无 Room 缓存 | Feed 每次进入都拉网络，加 Room + Paging3 可离线可用；发布也未做失败重排队 |
| 无草稿箱 | 发帖页退出后已选图片与文案不保留 |
| 无 ViewModel | 状态仍在 Compose `remember` + 全局单例里，发布页状态尤其多，重构到 MVVM 是下一步 |
| 只做深色主题 | 设计令牌已经抽好，但所有页面仍按深色硬编码 |
| 高德依赖用 `latest.integration` | 构建不可复现，答辩前应锁版本 |
| 单测只覆盖后端 | `imaging` / `agent` 包已经写成纯函数/可注入结构，加 JVM 单测成本很低 |

---

## 7. 参考

- CameraX 手动控制：<https://developer.android.com/media/camera/camerax>
- CLAHE 原始论文：Zuiderveld, *Contrast Limited Adaptive Histogram Equalization*, 1994
- 直方图匹配：Gonzalez & Woods, *Digital Image Processing*, Ch.3
- 任务型 Agent 与人在回路：参见 Human-in-the-loop / Tool-augmented LLM Agent 相关综述