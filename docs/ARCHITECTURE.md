# 架构与算法说明

本文档说明 v3 的两个技术主线是怎么落地的，写给论文的"系统设计"与"算法实现"章节用。

---

## 一、整体架构

```
┌──────────────────────────── Android (Jetpack Compose) ────────────────────────────┐
│                                                                                   │
│  UI 层      screens/FeedScreen · CameraScreen · FeedPostDetailActivity ...        │
│              pages/AiAssistantPanel                                               │
│                    │                                                              │
│  领域层     ┌──────┴───────┐                                                      │
│            imaging/        agent/                                                 │
│            ImageAnalyzer   AgentOrchestrator ── tools ──> imaging               │
│            AutoEnhancer    RulePlanner                                            │
│            ToneOps         AgentTimeline (UI)                                     │
│            HistogramMatcher                                                       │
│            Upscaler        ImageQuality (评估)                                    │
│            ImagePipeline                                                          │
│                    │                                                              │
│  数据层     server/ApiService (Retrofit + AuthInterceptor)                        │
│             tools/UserManager · SettingsManager · StateManager                    │
└───────────────────────────────┬──────────────────────────────────────────────────┘
                                │ HTTPS / HTTP (JSON + multipart)
┌───────────────────────────────▼──────────────────────────────────────────────────┐
│                          FastAPI                                                                      │
│  routers/  auth · users · posts · upload · ai                                     │
│  services/ images(Pillow) · post_service(批量计数) · llm(云端+本地兜底)           │
│  models/   SQLAlchemy 2.0  ───────  database/schema.sql（唯一真相）               │
└───────────────────────────────┬──────────────────────────────────────────────────┘
                                │
                          MySQL 8 (InnoDB, utf8mb4)
```

**分层意图**

- `imaging/` 全部是**纯计算**（像素数组进、像素数组出），不依赖 Activity/Compose，
  因此可以在 JVM 单测里直接验证，也方便移植到其他平台。
- `agent/` 只做**编排**，不碰像素细节；它通过 `AgentTool` 协议调用 `imaging/`。
- UI 只读 `AgentRun`（Compose State），编排器只写它 —— 单向数据流。

---

## 二、数字图像智能处理

### 2.1 为什么要"分析"这一步

固定滤镜的本质是 `f(像素) = 常量矩阵 × 像素`，它对任何输入做同样的事。
后果是：夜景被继续压暗、雪景一定过曝、偏黄的室内色温无法校正。

本项目把它换成 `f(像素) = 决策(分析(像素)) × 像素`。

### 2.2 分析（`ImageAnalyzer`）

先降采样到长边 320（统计量不需要全分辨率，速度提升两个数量级），然后计算：

| 指标 | 算法 | 用途 |
|---|---|---|
| `meanLuma` | `0.299R + 0.587G + 0.114B` 的均值 / 255 | 判断偏暗/偏亮 |
| `contrast` | 亮度标准差 / 255 | 判断反差大小 |
| `p2` / `p98` | 亮度直方图 2% / 98% 分位 | 自动色阶的拉伸区间 |
| `meanR/G/B` | 通道均值 | 灰度世界白平衡 |
| `colorCast` | 三通道均值的标准差 | 判断是否偏色 |
| `sharpness` | Laplacian 响应方差 | 清晰度的事实标准 |
| `noise` | 相邻像素差**中位数** × 1.4826 / √2 | 噪声估计 |

> 噪声用中位数而不是均值，是为了不被真实边缘（强梯度）污染 ——
> 这是稳健统计（robust statistics）的常规做法。

`ImageStats.qualityScore` 把上述指标加权成一个 0~100 的综合分，
作为 Agent"处理前后效果"的统一口径。

### 2.3 决策（`AutoEnhancer.recommend`）

纯函数，输入 `ImageStats`，输出 `Plan`。规则示例：

```
γ = ln(0.45) / ln(meanLuma)                 # 把平均亮度拉到 0.45
γ 夹在 [0.72, 1.45]                          # 防止死黑/死白
autoLevels = (p98 - p2) < 0.78               # 动态范围不足才拉伸
whiteBalance = 仅当 colorCast > 0.035        # 色偏在容差内不动
contrast = isFlat ? +0.30 : (contrast > 0.30 ? -0.12 : +0.06)
denoise  = noise>0.055 ? 3 : noise>0.038 ? 2 : noise>0.025 ? 1 : 0
sharpen  = 按 sharpness 分档，且 denoise>=2 时 ×0.65   # 先降噪再锐化
clahe    = 大光比/低反差时才开
vignette = 只有电影/暗调/胶片/莱卡才加
```

每一步都会生成一句中文 `reason`，直接显示在 Agent 时间线上 ——
这就是论文里说的"可解释性"。

### 2.4 执行（`ToneOps`）

| 算子 | 实现要点 |
|---|---|
| `autoLevels` | 用 p2/p98 建 256 项 LUT 做线性拉伸 |
| `whiteBalance` | 灰度世界假设，三通道分别建 LUT |
| `adjustExposure` | `out = in^γ`，同样用 LUT |
| `contrastCurve` | 以 0.5 为中心的正规化 sigmoid，避免硬裁剪 |
| `clahe` | 8×8 分块直方图 → `clipLimit` 裁剪并再分配 → 每块 CDF → **双线性插值**合并 |
| `unsharpMask` | 亮度平面做两遍滑动窗口方框模糊（O(n)，与半径无关）→ 用差值回写 RGB |
| `denoise` | 平坦区（|原始−平滑| < 阈值）才平滑，边缘保持 |
| `vignette` | 径向衰减，`innerRatio` 内不衰减，外按 `t²` 平滑过渡 |
| `grain` | **固定种子 LCG**，同一张图两次导出结果完全一致 |

> 关键更正：v1 里的 `sharpen` 与 `vignette` 只是"乘一个矩阵"，
> 它们既不是 USM 也不是暗角。v3 是真正的空间域算子。

### 2.5 评估（`ImageQuality`）

- `psnr`：逐像素 MSE → dB，相同返回 100
- `ssim`：8×8 分块的平均 SSIM（标准实现是 11×11 高斯窗，这里用分块近似，
  计算量小一个数量级，趋势一致 —— 论文中需注明口径）
- `Delta`：把处理前后的 质量分 / 清晰度 / 噪声 / 亮度 / PSNR / SSIM 打包

**注意口径**：调色类处理会显著降低 PSNR/SSIM，这不代表画质变差。
论文里应区分两类实验：
1. **保真类**（压缩、超分）：看 PSNR/SSIM
2. **调色类**（自动增强、风格迁移）：看清晰度/噪声/质量分 + 主观问卷

### 2.6 风格迁移（`HistogramMatcher`）

传统滤镜是"套一个固定 LUT"；直方图匹配是"让输出的亮度分布逼近参考图"。

```
对源图的每个亮度 v：
    在参考图的 CDF 中找使 CDF_ref(t) ≈ CDF_src(v) 的 t
    → LUT[v] = t
按 strength 与原图线性插值
```

本实现提供两条路径：
- `match(pixels, referenceProfile)`：以真实参考照片为准
- `profileOfBuiltin(style)`：用解析式 CDF 描述 8 种内置影调，不需要用户提供参考图

`ToneProfile.distanceTo()` 可以量化"匹配到位了没有"，
既是 UI 反馈，也是论文里"风格相似度"的指标。

### 2.7 超分（`Upscaler`）

```
Lanczos3 重采样（a=3，权重预计算并按相位归一化）
  → 保边降噪（抑制被一起放大的噪点）
  → USM（补偿重采样损失的高频）
```

这是**经典超分**，不会无中生有地造细节。论文里应与深度方法同表对比：

| 方法 | 预期 PSNR | 说明 |
|---|---|---|
| 双线性 | 基线 | `ImageQuality.bilinear` |
| 双三次 | +0.5~1 dB | `ImageQuality.bicubic` |
| Lanczos3 + USM（本文） | +1~2 dB | `Upscaler.upscaleLanczos` |
| ESPCN（待接入） | +2~4 dB | 实现 `UpscaleBackend` |

接入 TFLite 的位置：

```kotlin
object EspcnBackend : Upscaler.UpscaleBackend {
    override val name = "ESPCN (TFLite)"
    override val scale = 3
    override fun isReady() = modelFile.exists()
    override fun upscale(src: Bitmap): Bitmap { /* Interpreter.run */ }
}
```

---

## 三、智能 Agent

### 3.1 为什么不是"聊天框"

课题要的是：**用户可以让 Agent 实现「拍摄 → 修图 → 叠加滤镜 → 优化分辨率 →
匹配文案 → 自动上传」的智能处理过程。** 这是一个**任务型 Agent**，核心指标是
"能不能把 6 个步骤可靠地跑完"，而不是"聊得好不好"。

### 3.2 状态机

```
Idle
 └─> Running
      ├─ 分析 → 规划 → 执行（每步：RUNNING → OK / SKIPPED / FAILED+重试）
      ├─> AwaitingConfirm        ← 人在回路，默认停在这里
      │     ├─> Publishing ─> Done
      │     └─> 用户改文案 / 重试 / 放弃
      ├─> Failed（可重试）
      └─> Cancelled（用户取消 或 协程取消）
```

### 3.3 规划（`buildPlan`）

```
1. 先问后端 /api/ai/plan（带端侧分析结果 + 用户意图）
2. 拿回来的 steps 过一遍 sanitize：
      · 丢弃未知工具
      · 最多 8 步
      · upscale 强制挪到最后
3. 如果 LLM 不可用 / 返回空 → 用 RulePlanner 的规则计划
4. 无论谁出的计划，收尾步骤固定追加：
      [upscale?] → [caption?] → [upload?]
```

第 1 步的"用户意图"来自**自然语言指令**：拍摄页在 AI 开启时提供指令输入框
（"调成胶片感，降噪以后再超分"），拍照后随 `AgentOptions.userIntent` 交给 LLM
规划器；留空时用默认描述，行为与旧版一致。同一条指令在 `POST /api/ai/chat`
里也能获得处理计划（无图上下文走 `llm.local_plan` 的确定性关键词计划，
带图/带端上统计时走 LLM 规划并自动降级），助手面板以计划摘要气泡呈现。

**规则负责"保底正确"，LLM 负责"更懂意图"** —— 这是混合架构的核心表述。

### 3.4 执行（`AgentTools`）

每个工具都是"确定性执行 + 可读结果"：

```kotlin
interface AgentTool {
    val id: String            // 与后端 plan 的 tool 字段一致
    val title: String
    val description: String   // 给 LLM 看的
    suspend fun run(ctx: ToolContext, args: Map<String, Any>): ToolOutcome
}

sealed class ToolOutcome {
    data class Success(newImage: Bitmap?, note: String, metrics: String, data: Map<String,Any>)
    data class Failure(message: String, retryable: Boolean)
    data class Skip(reason: String)
}
```

图像在 `ToolContext.current` 里**以内存 bitmap 传递**，避免每一步都重新解码 JPEG。
需要联网的三步（caption / upload / publish）通过 `data` 把结构化结果回传给编排器。

**工具清单（论文的"Agent 能力表"）**

| tool | 作用 | 依赖 |
|---|---|---|
| `analyze` | 图像分析 | ImageAnalyzer |
| `auto_exposure` | γ 校正曝光 | ToneOps |
| `auto_white_balance` | 灰度世界白平衡 | ToneOps |
| `denoise` | 保边降噪 | ToneOps |
| `clahe` | 局部对比度 | ToneOps |
| `sharpen` | USM 锐化 | ToneOps |
| `apply_filter` | 8 种影调 | FilterProcessor |
| `match_style` | CDF 影调匹配 | HistogramMatcher |
| `vignette` | 径向暗角 | ToneOps |
| `upscale` | 2× 超分 | Upscaler |
| `caption` | 文案生成 | /api/ai/caption |
| `upload` | 上传成品 | /api/upload |
| `publish` | 发布作品 | /api/posts |
| `chat` | 追问 LLM | /api/ai/chat |

### 3.5 反思（Reflection）

两处：
1. **失败重试**：`ToolOutcome.Failure(retryable=true)` 自动重试一次
2. **效果回看**：处理完比较 `qualityGain`，如果客观分掉了超过 6 分，
   在时间线上提示"这是风格化本身带来的，不一定是坏事"

### 3.6 可观测性

`AgentRun` 里每一步都有：`status / durationMs / reason / detail / metrics`。
时间线 UI 直接渲染这些字段。

**这就是论文"实验与分析"章节的数据来源**：跑 20 张图，导出每步耗时与
Δquality / Δsharpness / Δnoise，就是一张现成的性能与效果表。

### 3.7 人在回路（Human-in-the-loop）

处理完默认停在 `AWAITING_CONFIRM`，展示：
- 原图 / 成品并排对比
- 每条文案（可"换一个"）
- 「就这么发」/「再调调」

只有用户在设置里显式打开 `autoPublish` 才会跳过这一步。
理由：自动发布的风险不可逆，而确认的成本只有一次点击。

---

## 四、后端设计要点

### 4.1 图片上传链路（v3 新增）

```
Android: Bitmap → compressToJpeg(长边 2560, q=92) → multipart
   ↓
FastAPI: /api/upload
   · 校验 content-type 与体积（20MB）
   · PIL 打开 → exif_transpose（把方向烘进像素，否则网页端看到躺着的图）
   · 缩放到长边 ≤ 4096 存原图 + 512 缩略图
   · 返回 { url, thumbnail_url, width, height }
   ↓
Android: 用返回的 url 调 /api/posts
```

后端 `create_post` 会**拒绝** `content://` 开头的 image_url —— 这类本地 URI
只有拍摄者自己的手机能解析，别人一律白图。这是 v2 最严重的功能缺陷
（旧库里真实存在 3 条这样的脏数据，迁移脚本会自动报出来）。

### 4.2 消灭 N+1

`services/post_service.py` 用 5 条 SQL 覆盖一页作品的：
点赞数、评论数、当前用户是否点赞/收藏、是否已关注作者。

```python
like_counts    = SELECT post_id, COUNT(*) ... GROUP BY post_id
comment_counts = SELECT post_id, COUNT(*) ... GROUP BY post_id
liked_set      = SELECT post_id WHERE user_id = ?
favorited_set  = SELECT post_id WHERE user_id = ?
followed_authors = SELECT following_id WHERE follower_id = ?
```

作者信息通过 `joinedload(Post.author)` 一次 JOIN 取回。

### 4.3 地图视口

```python
GET /api/posts/map?min_lat&max_lat&min_lng&max_lng&limit=200
```

索引必须拆成 `idx_lat(latitude)` + `idx_lng(longitude)` ——
复合索引 `(latitude, longitude)` 对经度范围查询无效（MySQL 用不了第二个列的范围条件）。

客户端在地图 `onCameraChangeFinish` 里取 `projection.visibleRegion`，
做 320ms 防抖后带 bbox 请求。

### 4.4 大模型接入

`services/llm.py` 支持任何 OpenAI 兼容端点：

```env
LLM_BASE_URL=https://dashscope.aliyuncs.com/compatible-mode/v1
LLM_API_KEY=sk-xxx
LLM_CHAT_MODEL=qwen-plus
LLM_VISION_MODEL=qwen-vl-max
```

不配置就自动降级：

| 能力 | 云端 | 本地兜底 |
|---|---|---|
| 文案 | 视觉大模型看图写字 | 确定性模板（blake2b 哈希选模板） |
| 对话 | 对话模型 | 5 条关键词规则 |
| 处理计划（chat 附带） | LLM 规划（带图/统计时） | 关键词→工具的确定性计划（`local_plan`） |
| 规划 | LLM 输出 JSON 计划 | `RulePlanner` 规则计划 |
| 增强 | —— | Pillow 真实处理（对比度/亮度/USM/超分） |

> 本地兜底必须**确定性**：旧版用 `hash(image_url)`，受 `PYTHONHASHSEED` 随机化影响，
> 同一张图每次重启文案都变，实验无法复现。v3 改用 `hashlib.blake2b`。

---

## 五、数据模型

```
users ─┬─< posts ─┬─< likes
       │          ├─< favorites
       │          ├─< comments
       │          └─< ai_process_records
       ├─< follows (follower_id / following_id)
       └─< ai_process_records
```

要点：

- `posts.deleted_at` 软删除，所有读查询统一过滤（`post_service.post_query`）
- `posts.status` 审核状态（`pending/approved/rejected`）
- `posts.UNIQUE(user_id, num)` 防止同一用户作品序号重复，冲突时服务端重试
- `ai_process_records.duration_ms` 记录每次 AI 处理耗时，是性能表的数据来源
- `ai_process_records` 的 `input_url / output_url / params / status` 构成完整的处理审计链

---

## 六、答辩时可能被问到的口径

**Q：你的"智能"体现在哪？**
> 不是滤镜本身，而是"看情况"。同一组算法，夜片会自动提亮并降噪，
> 雪景会自动压曝光，偏黄的室内会自动校白平衡，平的照片会自动拉反差——
> 这些决策全部由 `ImageAnalyzer` 算出的指标驱动，且每条决策都有中文理由。

**Q：Agent 和直接写死一个流程有什么区别？**
> 写死的流程对每张图做同样的事；这里的第一步是分析，规划器会根据分析结果
> 决定"要不要降噪、先降噪还是先锐化、要不要超分"。而且有状态机、有失败重试、
> 有最终指标校验、有人工确认点，可以中断和回滚。

**Q：LLM 挂了怎么办？**
> 三条链路都有确定性兜底，断网状态下完整流水线照样能跑完，
> 只是文案从"看图写"退化成"按场景套模板"。这点在 `llm.py` 里是明确实现的。

**Q：处理前后怎么证明变好了？**
> `ImageQuality` 会输出 PSNR/SSIM/清晰度/噪声/综合质量分的前后对比，
> 时间线上直接可见。客观指标 + 主观问卷（5 分制）两条证据。