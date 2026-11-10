# v2 → v3 改动清单

> 对应评审报告里 P0-1 ~ P0-5 与 30 余条 Bug。每条都标注了文件位置与验证方式。

---

## 0. 验收状态

| 项 | 状态 |
|---|---|
| 后端单元/集成测试 | ✅ 33 个用例全绿（`pytest backend/tests`） |
| 真实 MySQL 端到端验收 | ✅ 22 项全通过（上传 → 发布 → 地图 → 点赞 → 文案 → 增强 → 超分 → 软删除） |
| `database/schema.sql` 可独立建库 | ✅ 32 列全部对齐，索引齐全 |
| 旧库迁移 | ✅ `migrate_v3.py` 已在本机 `mpfor200` 上成功执行 17 项变更 |
| Android 编译 | ⚠️ 未能验证（本机无 JDK/Android SDK）。已做括号配平、悬空引用、未使用导入的静态检查 |
| 画廊/详情等页面真机回归 | ⚠️ 未验证，需你在 Android Studio 里跑一遍 |

---

## 1. P0 级问题

### P0-1 图片上传链路（新增）

**问题**：`CameraScreen` 把 `content://media/external/images/media/12345`
直接当 `image_url` 发给后端。这个 URI 只有拍摄者自己的手机能解析，
换设备/换账号一律白图。旧数据库里**真实存在 3 条这样的脏数据**
（`posts.id = 7, 8, 12`，迁移脚本会打印出来）。

**改动**

| 文件 | 内容 |
|---|---|
| `backend/app/routers/upload.py` | 新增 `POST /api/upload`：格式/体积校验 → PIL `exif_transpose` → 缩放 → 原图 + 512 缩略图落盘 → 返回 URL |
| `backend/app/services/images.py` | 新增：`load_image` / `store_image` / `save_bytes` / `remove_stored` |
| `backend/app/main.py` | 挂载 `/static/uploads`；`create_post` 拒绝 `content://` 开头的 URL |
| `backend/app/routers/posts.py` | `create_post` 增加 `content://` 校验与缩略图推导（`xxx.jpg → xxx_t.jpg`） |
| `server/ApiService.kt` | 新增 `@Multipart uploadImage(...)` 与 `UploadResult` |
| `imaging/ImageIo.kt` | 新增 `compressToJpeg(bitmap, maxEdge=2560, q=92)` |
| `agent/AgentTools.kt` | `Upload` 工具：压缩 → multipart → 回传 `url / thumbnail_url / width / height` |

**验证**：`tests/test_api.py::test_upload_creates_thumbnail`、
`test_create_post_rejects_content_uri`、`test_publish_with_uploaded_image`；
线上验收 `[PASS] 上传图片 / 返回缩略图 / 静态图可访问 / 拒绝 content:// 入库`。

---

### P0-2 `/api/ai/enhance` 不再原样返回入参

**问题**：旧实现 `pass` 掉，`return AiEnhanceResponse(output_url=body.image_url, ...)`
—— 端到端 3 次网络请求，0 像素变化。

**改动**：`backend/app/routers/ai.py`

```python
_apply_enhance(img, enhance_type, style):
  enhance  → 对比度 ×1.10 + 亮度 ×1.03 + USM(radius=1.0, 110%)
  upscale  → Lanczos 2× + USM
  colorize → 饱和度 ×1.25
  style    → 8 种风格各自的 饱和/对比/亮度 系数
```

返回 `{output_url, process_id, provider, notes[]}`，`notes` 是中文处理说明，
供 Agent 时间线展示。

**验证**：`test_enhance_really_changes_pixels`（断言 `output_url != image_url`）、
`test_enhance_upscale_doubles_size`（断言输出尺寸翻倍）。

---

### P0-3 "AI Agent"从关键词匹配变成真编排

**问题**：旧 `ai.py` 的 `/chat` 是 `if "文案" in msg ... elif`；`AiAssistantPanel`
里连 `TextField` 都没有，只能看不能输入。

**改动**：新增整个 `agent/` 包

| 文件 | 职责 |
|---|---|
| `AgentModels.kt` | `AgentStatus` 状态机、`AgentStepResult`、`AgentRun`（Compose State 数据契约） |
| `AgentTool.kt` | 工具协议 + `ToolContext` + `ToolOutcome` |
| `AgentTools.kt` | 14 个工具实现 |
| `RulePlanner.kt` | 规则规划器 + LLM 计划的安全过滤（未知工具丢弃、upscale 强制置尾、最多 8 步） |
| `AgentOrchestrator.kt` | 规划 → 执行 → 失败重试 → 指标校验 → 人在回路 |
| `AgentTimeline.kt` | 时间线 UI：逐步耗时、理由、指标、前后对比图、换文案/重试/取消 |

后端配套：
- `services/llm.py`：OpenAI 兼容端点（DashScope / GLM / DeepSeek / Ollama），
  全部包 `LlmUnavailable`，失败降级
- 新增 `POST /api/ai/plan`：接收端侧 `stats`，返回结构化处理计划
- 新增 `GET /api/ai/records`：处理审计流水

**验证**：`test_plan_returns_empty_steps_without_llm`、`test_chat_falls_back_to_local`、
`test_ai_records_audit_trail`。

---

### P0-4 schema / models 字段漂移

**问题**：`schema.sql` 比 `models.py` 少 6 个字段（`pixel_width/pixel_height/ev_value/
taken_at/gps_altitude/gps_accuracy`），按 SQL 建库后 `/api/posts` 直接
`Unknown column` 500。

**改动**

| 文件 | 内容 |
|---|---|
| `database/schema.sql` | 补齐 32 列；`posts` 的 URL 字段加长到 512；新增 `status` / `deleted_at`；`UNIQUE(user_id, num)`；索引拆成 `idx_lat` + `idx_lng`；`ai_process_records` 加 `duration_ms` |
| `backend/app/models.py` | 与 schema.sql 逐字段对齐（文件头写明"唯一真相是 schema.sql"） |
| `database/migrate_v3.py` | 幂等迁移：`information_schema` 探测后再 ALTER（**MySQL 8 不支持 `ADD COLUMN IF NOT EXISTS`**，纯 SQL 做不到幂等） |
| `backend/app/main.py` | `create_all` 改为可选（`AUTO_CREATE_TABLES`，默认 true 仅作开发兜底），并加 `/healthz` |

**验证**：`_dev/verify_schema.py` 用 schema.sql + seed.sql 从零建库成功，
32 列、索引 `uk_user_num / idx_lat / idx_lng / idx_status_deleted` 全部就位。

---

### P0-5 "优化分辨率"从 0 实现

**问题**：只有一个 `resolutionUpscale` 开关，没有任何代码读它。

**改动**
- `imaging/Upscaler.kt`：Lanczos3（a=3，按相位预计算归一化权重）→ 保边降噪 → USM
- `imaging/ImageQuality.kt`：`bilinear` / `bicubic` 两个基线实现，供论文对比表
- `agent/AgentTools.kt` 的 `upscale` 工具接入流水线（带 40MP 上限保护）
- `Upscaler.UpscaleBackend` 接口：接 TFLite ESPCN 的接入点

**验证**：线上验收 `[PASS] upscale 尺寸翻倍 1600x1200`。

---

## 2. Android 端 Bug 修复

| # | 位置 | 问题 | 修复 |
|---|---|---|---|
| 1 | `CameraScreen.kt` `applyCameraControls` | `setExposureCompensationIndex(evIndex)` 把 0..12 的**下标**当档位下发，实际范围变成 0~+4EV | 用 `exposureState.exposureCompensationStep` 反算 index，并夹到 `exposureCompensationRange` |
| 2 | 同上 | EV 有三套映射：显示 13 档、下发用下标、入库又是 9 档（显示 `0.0` 却存 `+0.5`） | 统一成 `evOptions` + `evValues` 一份真相，`snapEv = evOptions[evIndex]` |
| 3 | 同上 | 手动 ISO 只设 `SENSOR_SENSITIVITY` 不设曝光时间，AE_OFF 下取景会发黑 | 任一参数手动即整体切 AE_OFF，另一项用安全默认值补齐（`shutterNanos()` 抽取为顶层函数） |
| 4 | `onImageSaved` | `filtered.recycle()` 之后还读 `filtered.width/height`（未定义行为） | 先取宽高再回收；同时用 `ImageIo.decodeSampled` 降采样解码，避免 4000×3000 全尺寸解码 OOM |
| 5 | `CameraScreen` | `aiEnabled` / `showAiDialog` / `aiEnhanceType` 三个状态声明后从未使用，"AI 自动拍摄"没有入口 | 删除两个占位变量；`aiEnabled` 接入画面右上角 `AI ON/OFF` 开关，开启后拍照结束自动跑 Agent 流水线 |
| 6 | `FeedPostDetailActivity.kt` | `isFollowed` 恒为 `false`，已关注的作者再进详情按钮还显示"关注"，点一下反而是取关 | 后端 `PostItem` 增加 `followed`；客户端 `isFollowed = loadedPost.followed`；`followed` 由 `post_service` 批量查询 |
| 7 | 同上 | 点赞后本地 `likeCount ± 1` 与服务端可能不一致 | `LikeResponse` 增加 `like_count`，直接用服务端返回值 |
| 8 | `FeedScreen.kt` | `demoPosts` + `FeedPost` 共 289 行死代码（0 引用） | 删除 |
| 9 | `FeedScreen.kt` 地图 | 一次性拉全表、无视口监听、"拖动地图什么都不会发生" | 新增 `onCameraChangeFinish` + bbox 请求 + 320ms 防抖 + 请求取消；后端 `/map` 支持 bbox 与 limit |
| 10 | `FeedScreen.kt` 地图 | `selectedPost = mapPosts.firstOrNull()` 与 `animateCamera(bounds)` 抢相机，镜头乱跳；且每次数据变化都 fit bounds 会形成请求死循环 | 删除首条自动选中；新增 `didInitialFit`，只在首次加载时 fit |
| 11 | `FeedScreen.kt` 地图 | Marker 用默认红色水滴 | 改为品牌青色统一色标；缩略图 Marker 留 TODO（需异步加载 + 圆形裁切） |
| 12 | `FeedScreen.kt` 地图 | setOnMarkerClickListener 写在数据刷新里，空了就没监听 | 保持现状但加了空数据早退保护 |
| 13 | 全端 `AsyncImage` | 直接吃后端返回的相对路径 `/static/uploads/x.jpg` | 新增 `ApiClient.resolveImageUrl()`，Feed / 详情 / 个人页 / 地图卡片统一走它 |
| 14 | `server/ApiService.kt` | `BASE_URL` 硬编码 `http://10.215.180.165:3000/` | 改为 `BuildConfig.API_BASE_URL`，由 `gradle.properties` 的 `apiBaseUrl` 注入 |
| 15 | 同上 | 每个接口手工传 `@Header Authorization`，`searchPosts/getMapPosts/getPost` 漏传导致 `liked/followed` 永远 false | 新增 `AuthInterceptor`，`UserManager` 在 `init` 里注册 `tokenProvider`；保留可选 token 形参以兼容旧调用点 |
| 16 | 同上 | `HttpLoggingInterceptor.Level.BODY` 在 release 也开，会把 token 和密码打进 logcat | 改为 `BuildConfig.VERBOSE_LOG`（debug=true / release=false） |
| 17 | 同上 | 上传大图 10s 超时不够 | write timeout 提到 60s |
| 18 | `AndroidManifest.xml` | `usesCleartextTraffic="true"` 全局放行明文 | 改用 `networkSecurityConfig`：release 只放行高德域名 + 本机地址，debug 由 `src/debug/res/xml/` 覆盖为全放行 |
| 19 | `AndroidManifest.xml` | minSdk=28 但缺 `WRITE_EXTERNAL_STORAGE`，Android 9 保存照片必失败 | 补 `maxSdkVersion="29"` 的写权限 |
| 20 | `themes.xml` | `parent="android:Theme.Material.Light.NoActionBar"` → 冷启动白屏闪烁 | 改深色主题 + `windowBackground=#050505` + 透明状态栏 |
| 21 | `app/build.gradle.kts` | 引用了不存在的 `proguard-rules.pro` | 新建该文件，含 Retrofit / Moshi / 高德 / 协程的保活规则 |
| 22 | 同上 | 未使用 `com.github.Dimezis:BlurView`（0 引用） | 移除依赖（`lock` 版本不可复现，且未被使用） |
| 23 | 同上 | `latest.integration` 构建不可复现 | 保留但加 TODO 注释说明答辩前须锁版本（**未擅自改动，怕锁错版本导致你编译不过**） |

---

## 3. 后端 Bug 修复

| # | 位置 | 问题 | 修复 |
|---|---|---|---|
| 1 | `ai.py` | `templates[hash(image_url) % 5]` 受 `PYTHONHASHSEED` 影响，重启后同一张图文案就变 | 改 `hashlib.blake2b` 确定性哈希 |
| 2 | `ai.py` | `elapsed` 算出来从不使用 | 写入 `ai_process_records.duration_ms` |
| 3 | `posts.py` | `db.delete(post)` 依赖（可能不存在的）数据库级联 | 改软删除 `deleted_at`，所有读查询统一过滤 |
| 4 | `posts.py` | `author` 关系无 `joinedload`，N+1 仍在 | `post_query()` 统一 `joinedload(Post.author)` |
| 5 | `posts.py` | `/map` 返回全表 | 支持 bbox + limit，索引拆 `idx_lat` / `idx_lng` |
| 6 | `posts.py` | `view_count` 每次请求都 +1（自己刷也算） | 作者本人访问不计数 |
| 7 | `posts.py` | 点赞"查-删-插"并发有竞态，返回不带计数 | 捕获 `IntegrityError`；`LikeResponse` 返回 `like_count` |
| 8 | `posts.py` | `latitude = body.latitude if body.latitude != 0.0 else post.latitude` → 永远无法清除定位 | 新增 `PostUpdateRequest`，用 `Optional` 区分"没传"和"传了 0" |
| 9 | `posts.py` | `max(num)+1` 并发重号 | 加 `UNIQUE(user_id, num)` + `IntegrityError` 重试 3 次 |
| 10 | `users.py` | 独立实现 `_post_to_item`，每条 5 次 SQL，且漏了 5 个字段 | 删除，统一走 `post_service` |
| 11 | `users.py` | 收藏列表 N 条查 N 次 | `IN` 一次查完并按收藏时间排序 |
| 12 | `auth.py` | `account_id = f"BW{10001+count}"`，删用户后复用号段必撞 | 先插入拿自增 id，再 `BW{10000+id}` |
| 13 | `main.py` | `allow_origins=["*"] + allow_credentials=True` 是 CORS 非法组合 | 改 `allow_origin_regex` 匹配本机/局域网 |
| 14 | `main.py` | `create_all` 吞异常，DB 挂了服务照样起 | 改可选 + 新增 `/healthz` 明确暴露数据库状态 |
| 15 | `config.py` | 缺 `STRICT_SECRET_CHECK`，默认 JWT 密钥可上生产 | 新增开关，打开后仍用默认密钥则拒绝启动 |
| 16 | `requirements.txt` | 缺 `Pillow` / `python-multipart` / `requests` / `pytest` / `httpx` | 补齐并分组注释 |
| 17 | 旧 `test_api.py` / `test_v2.py` | 硬编码 `localhost:3000`、在 import 时就发请求、依赖手工数据的脚本 | 删除，由 `backend/tests/` 的 33 个 pytest 用例取代 |
| 18 | 全后端 | 零测试 | 新增 `tests/conftest.py` + `tests/test_api.py`（自动建独立测试库、临时上传目录、LLM 强制关闭保证可复现） |

---

## 4. 图像处理模块重构

| v2 | v3 |
|---|---|
| `tools/FilterProcessor.apply(bitmap, style: Int)`，魔法数字 0..7 与 `styles` 列表位置隐式对齐 | `imaging/FilterProcessor.apply(bitmap, style: PhotoStyle, strength)`，枚举驱动 + 支持强度；保留 `apply(bitmap, Int)` 重载 |
| 8 个静态 ColorMatrix，"sharpen" 其实是通道微调、"vignette" 其实是整体压暗 | 新增 `ToneOps`：真 USM（可分离方框模糊）、真径向暗角、CLAHE、保边降噪、确定性颗粒 |
| 没有分析，任何图同样处理 | `ImageAnalyzer` + `ImageStats` + `AutoEnhancer.recommend` 的自适应闭环 |
| `addGrain` 全图 `getPixels/setPixels` 且 `Random()` 无种子 → 不可复现 | `ToneOps.grain` 固定种子 LCG；>6MP 时跳过 |
| 不可测试 | `imaging/` 全部为纯函数，可在 JVM 单测 |

**滤镜命名统一**：v2 有三套（相机里"日系/胶片/通透…"、SettingsManager 默认值
"通透自然"、后端 seed "通透自然/冷调胶片/暖调复古/清新绿调/黑白极简"）。
v3 以 `PhotoStyle` 枚举为准，取值与后端 seed / `ai.py` 保持一致。

---

## 5. 文档

| 文件 | 内容 |
|---|---|
| `README.md` | 项目定位、两级技术主线、快速开始、目录结构、设计取舍、已知限制 |
| `docs/ARCHITECTURE.md` | 分层架构、算法细节（含公式）、Agent 状态机与工具表、后端设计、数据模型、答辩口径 |
| `docs/CHANGELOG-v3.md` | 本文件 |

---

## 6. 没做 / 建议后续做

1. **Android 编译验证** —— 本机无 JDK/Android SDK，Kotlin 侧只做了静态检查。
   请在 Android Studio 里跑一次 `Build > Make Project`，大概率只有少量小问题
   （最可能是某个 import 名字没对上）。
2. **MVVM 重构** —— 状态仍在 `remember` + 全局单例里。引入 ViewModel + Repository
   + Room 是下一步，但影响面大，不适合在答辩前动。
3. **Room 任务持久化** —— 现在 Agent 任务在内存里，杀进程就丢。加 Room 后可断点续跑。
4. **TFLite 超分** —— 接口已留好（`Upscaler.UpscaleBackend`），模型文件与
   `org.tensorflow.lite` 依赖需要单独加。
5. **地图缩略图 Marker** —— 需要异步加载 + 圆形裁切，代码里有 TODO。
6. **高德依赖锁版本** —— 答辩前务必把 `latest.integration` 换成固定版本号。
7. **把 `/api/ai/records` 做成一个"处理历史"页面** —— 数据已经齐了，
   UI 还没做，做出来就是论文里"可追溯流水线"的实物证据。