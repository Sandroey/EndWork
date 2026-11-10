# 「留白 / MPfor200」毕设项目评审与改进方案

> 评审对象：`D:\AndroidStudioProjects\200MP.rar`（解压后 5897 个文件，其中源码 57 个文件 / 10674 行）
> 课题：基于数字图像智能处理和智能 Agent 的移动端应用设计与实现
> 评审基准日：2026-11-01

---

## 0. 一句话结论

**外壳已经做得很好，但题目里的两个关键词——"智能图像处理"和"智能 Agent"——目前基本上是空的。**

- 你能拿出来的"智能处理"，实际是 8 组手写的 3×4 `ColorMatrix` 常量矩阵（`FilterProcessor.kt`），没有任何分析、没有模型、没有自适应性；
- 你能拿出来的"智能 Agent"，实际是一个 `if/elif` 关键词匹配 + 5 条写死的文案模板（`backend/app/routers/ai.py`）；
- "智能构图"是静态网格线 + 重力传感器水平仪；"AI 增强"接口 `pass` 掉了，返回输入 URL 原样返回。

如果按现在这个状态去答辩，老师第一个问题——"**你的智能体现在哪一步？**"——你只能回答"滤镜是智能的"。这是有风险的。

好消息是：**社交/社区/地图/相机这条"应用"主线是通的、UI 完成度相当高、数据库和接口设计有专业水准**。剩下要补的是"算法内核"和"Agent 编排"两块，这两块恰好是可以在 4～6 周内做出可演示、可量化、可写进论文成果的东西。本文档的核心目的就是把这两块从"口号"变成"工程"。

---

## 1. 现状全景

### 1.1 代码规模

| 模块 | 文件数 | 行数 | 说明 |
|---|---:|---:|---|
| `MPfor200/app`（Android 主模块）| 36 | 8448 | Kotlin + Jetpack Compose |
| `MPfor200/core`（LiquidGlass 玻璃拟态库）| 7 | 1199 | 第三方 Java 库，已内置为 module |
| `backend/app`（FastAPI）| 12 | 855 | 用户/帖子/社交/AI 四个 router |
| `database`（MySQL DDL + 种子）| 2 | 172 | `schema.sql` / `seed.sql` |
| **合计** | **57** | **10674** | — |

单文件最大：`FeedScreen.kt` 1490 行、`CameraScreen.kt` 1238 行 —— 这两个文件已经开始"失控"，是重构的首要目标。

### 1.2 技术栈实况

| 层 | 用了什么 | 是否合理 |
|---|---|---|
| UI | Jetpack Compose + Material3 + 自研"液态玻璃"（LiquidGlass native 叠加层）| ⚠️ 视觉效果出色，但实现方式是用原生 View 手工对齐 Compose 像素坐标，属于技术债 |
| 相机 | CameraX 1.4.2 + Camera2Interop | ✅ 方向正确 |
| 图像处理 | `android.graphics.ColorMatrix`（纯静态矩阵）| ❌ 这是整个课题最大的空洞 |
| 地图 | 高德 3D 地图 + 定位 + 搜索（`latest.integration`）| ⚠️ 能用，但版本不可复现、无聚合、无视口查询 |
| 网络 | Retrofit + Moshi + OkHttp | ⚠️ 可用，但 token 手工透传、BASE_URL 硬编码 |
| 状态 | **全局 `object` 单例 + Compose `remember`** | ❌ 无 ViewModel / 无 Repository / 无 Room / 无 DI |
| 后端 | FastAPI + SQLAlchemy 2.0 + MySQL + JWT(bcrypt) | ✅ 架构选型专业，实现细节有坑 |
| AI 推理 | **无**（没有 TFLite / ONNX / ML Kit / MediaPipe）| ❌ 依赖清单里一个推理框架都没有 |
| LLM | **无**（后端是模板字符串）| ❌ |

### 1.3 完成度矩阵

| 需求（你描述的）| 完成度 | 备注 |
|---|---:|---|
| 首页刷用户文章 | 85% | 有列表/详情/点赞/收藏/评论/关注，但**无分页、无下拉刷新、无缓存** |
| 地图看他人照片和定位 | 60% | 有 marker 和点位卡片，但**标记无图、无聚合、拖地图不加载新数据** |
| 拖动地图具体查看 | 20% | 只有 `animateCamera`，没有视口监听 |
| 拍摄点打卡 | 50% | 有 GPS + 逆地理编码，但精度/回填/失败兜底很弱 |
| 手动操作参数 | 70% | 快门/ISO/EV 真的下发到了 Camera2，但有严重取值 bug（见 §4.3）|
| 交给 AI 自动操作 | **5%** | 只有 `aiEnabled` 一个从未被读的布尔量 |
| 智能构图 | 15% | 静态网格线 + 水平仪，无主体识别 |
| 智能滤镜 | 30% | 8 组固定矩阵，无自适应、无预览缩略图、无强度调节 |
| 拍摄→修图→滤镜→超分→文案→上传 全流程 Agent | **10%** | 有顺序调用（`runSmartPipeline`），但无决策、无工具、无状态机、无回滚 |
| 优化分辨率 | **0%** | 完全没有超分实现（连 Lanczos 都没有）|
| 匹配文案 | 10% | 5 条模板随机取 |

---

## 2. 五个"必须马上处理"的致命问题（P0）

这五条不解决，任何后续功能都是空中楼阁。

### P0-1　没有图片上传，整个多用户闭环是假的 🔴 最高优先级

`CameraScreen.kt:699` 把本地 URI 直接传给后端：

```kotlin
val savedUri = saveBitmap(ctx, filtered)          // 返回 "content://media/external/images/media/12345"
...
runSmartPipeline(imageUrl = savedUri, ...)        // 原样发给服务端
```

后端 `posts.py:158` 也只是把这个字符串存进 `posts.image_url`。

**后果**：
- 你自己的手机能看到图（因为 Coil 能解析 `content://`），换第二台手机、换模拟器、老师用自己的账号打开 —— **全是空白图**；
- `seed.sql` 里所有示例图都是 Unsplash 公网 URL，所以演示时"看起来正常"，一旦上传自己的照片就露馅；
- 缩略图 `thumbnail_url`、AI 处理结果 `processed_url` 两个字段永远为空。

**这是答辩现场最容易翻车的点**：老师拿自己手机注册一个号，发一张图，你再用自己的号去看 —— 图片不显示，且数据库里存着一个 `content://` 字符串，无法解释。

**修复方案（必须做，工作量约 1 天）**

后端新增上传接口（需要先 `pip install python-multipart pillow` 并写进 `requirements.txt`）：

```python
# app/routers/upload.py
import io, uuid, os
from pathlib import Path
from fastapi import APIRouter, Depends, UploadFile, File, HTTPException
from PIL import Image, ImageOps

UPLOAD_DIR = Path(os.getenv("UPLOAD_DIR", "static/uploads"))
UPLOAD_DIR.mkdir(parents=True, exist_ok=True)
router = APIRouter(prefix="/api/upload", tags=["upload"])

MAX_BYTES = 20 * 1024 * 1024
ALLOWED = {"image/jpeg", "image/png", "image/webp"}

@router.post("")
async def upload(file: UploadFile = File(...), user=Depends(get_current_user)):
    if file.content_type not in ALLOWED:
        raise HTTPException(415, "仅支持 JPEG/PNG/WebP")
    raw = await file.read()
    if len(raw) > MAX_BYTES:
        raise HTTPException(413, "图片超过 20MB")

    img = Image.open(io.BytesIO(raw))
    img = ImageOps.exif_transpose(img)          # 关键：先把 EXIF 方向烘进像素
    img.thumbnail((4096, 4096))                 # 防超大图打爆内存

    stem = uuid.uuid4().hex
    full = UPLOAD_DIR / f"{stem}.jpg"
    thumb = UPLOAD_DIR / f"{stem}_t.jpg"
    img.convert("RGB").save(full, "JPEG", quality=92, optimize=True)
    img.convert("RGB").copy().resize((512, int(512 * img.height / img.width))).save(thumb, "JPEG", quality=85)

    base = os.getenv("PUBLIC_BASE_URL", "")
    return {
        "url": f"{base}/static/uploads/{full.name}",
        "thumbnail_url": f"{base}/static/uploads/{thumb.name}",
        "width": img.width, "height": img.height,
    }
```

`main.py` 里挂静态目录：`app.mount("/static", StaticFiles(directory="static"), name="static")`。

客户端：拍照存本地 → **后台压缩上传 → 拿到 URL → 再 createPost**。压缩建议：

```kotlin
// 长边 2560 / quality 90，既保证观感又把 20MB 压到 1~2MB
private fun compressForUpload(src: Bitmap, longEdge: Int = 2560, q: Int = 90): ByteArray
```

> ⚠️ 顺带提醒：`PostCreateRequest` 目前**没有** `thumbnail_url` / `processed_url` / `ai_caption` / `ai_enhanced` 字段，即使你上传了缩略图也存不进去。要一起补。

---

### P0-2　"AI 增强"是一个空函数，返回的是入参 🔴

`backend/app/routers/ai.py:50-71`：

```python
@router.post("/enhance", response_model=AiEnhanceResponse)
def enhance(body: AiEnhanceRequest, ...):
    start = time.time()
    # TODO: 接入即梦API或本地图像处理算法
    elapsed = int((time.time() - start) * 1000)      # elapsed 算出来但从未使用
    ...
    return AiEnhanceResponse(output_url=body.image_url, process_id=record.id)  # 原样返回
```

客户端 `CameraScreen.kt:940-956` 调完这个接口，只是**丢掉了返回值**，然后在 Toast 里说"AI 增强失败"或者什么都不说。

**也就是说：整条"AI 增强"链路，端到端做了 3 次网络请求，处理结果是 0 像素变化。** 这件事任何懂行的老师看一眼代码就能发现。

**修复方向**：见 §6 的完整算法设计。至少先让它"真的改一个像素"。

---

### P0-3　"AI Agent"不存在，只有一个关键词 if-else 🔴

`ai.py:33-47` 是全部"Agent"：

```python
if any(kw in msg for kw in ["文案", "描述", "配文"]):
    return AiChatResponse(reply=f"根据图片内容，为你生成文案：\n「{_generate_caption(...)}」")
elif any(kw in msg for kw in ["增强", "美化", "清晰", "锐化"]):
    return ... 硬编码字符串
elif ... "滤镜" ...
elif ... "构图" ...
else: return ... 自我介绍
```

而且 `_generate_caption` 里还有一个隐藏 bug：

```python
return templates[hash(image_url) % len(templates)]
```

**Python 3 的 `hash(str)` 受 `PYTHONHASHSEED` 随机化影响，进程重启后同一张图会得到不同文案。** 这不是"AI 有创造性"，这是不可复现的 bug。写论文做实验时你会被它坑死。

另外 `AiAssistantPanel.kt`（首页那个悬浮 AI 面板）里**根本没有 `TextField`**：`input`、`keyboardController` 两个 state 声明了但从未使用，`loading` 也从来没有被置为 `true`，所以整块面板只能看、不能输入。真正能聊天的只有 `FeedAiScreen`（`FeedScreen.kt:1381`）。

**修复方向**：见 §7 的 Agent 架构设计。这是本课题**最核心的创新点**，不能糊弄。

---

### P0-4　`schema.sql` 和 `models.py` 字段不一致，用 SQL 建库会直接 500 🔴

对比一下：

| 字段 | `models.py` | `schema.sql` |
|---|---|---|
| `pixel_width` / `pixel_height` | ✅ 有 | ❌ **缺失** |
| `ev_value` | ✅ | ❌ **缺失** |
| `taken_at` | ✅ | ❌ **缺失** |
| `gps_altitude` / `gps_accuracy` | ✅ | ❌ **缺失** |

而 `posts.py:31-34` 每次查列表**都会**读这些字段：

```python
pixel_width=p.pixel_width, pixel_height=p.pixel_height,
ev_value=p.ev_value or "",
gps_altitude=p.gps_altitude or 0.0, gps_accuracy=p.gps_accuracy or 0.0,
```

同时 `main.py:9-12` 的 `Base.metadata.create_all()` 只会**建缺失的表，不会给已有表加列**。

**结论**：如果你按 `schema.sql` 建库，`/api/posts` 一调就是 `Unknown column 'posts.pixel_width'` 500 错误。如果你完全靠 `create_all` 建库，那么 `schema.sql` 里那些 `ON DELETE CASCADE` **全部不会生效**（SQLAlchemy 建 FK 时不带 CASCADE），`posts.py:274` 那句注释"级联删除 likes/favorites/comments"就会变成 `1451 Cannot delete or update a parent row`。

**修复**：二选一，不要两个都当真。

- 推荐方案：`schema.sql` 作为唯一真相，`models.py` 从它对齐；`main.py` 里**删掉** `create_all`（或只在 `DEBUG` 下用于 SQLite 单测）。
- 或者：引入 Alembic，用 ORM 做唯一真相，自动生成迁移。
- 无论哪条，先补上缺的 5 个字段。

---

### P0-5　"优化分辨率"完全没有实现 🔴

课题描述里明确写了"叠加滤镜-优化分辨率"，但全项目搜索 `super` / `upscale` / `resize` 关键字，只有：
- `resolutionUpscale` 一个 SharedPreferences 开关（`SettingsManager.kt:44`），**没有任何代码读取它**；
- `AiEnhanceRequest.enhance_type` 允许传 `"upscale"`，但后端直接 `pass`。

也就是说这个功能是**从 UI 到后端都不存在**的。必须补，方案见 §6.4。

---

## 3. 分模块详细评审

### 3.1 后端（FastAPI）

#### ✅ 做得对的地方（答辩时值得主动讲）

1. **批量查询解决 N+1**（`posts.py:39-66`）——`_batch_counts` 用 4 条 SQL 替代了 4N 条，这是有工程意识的做法。
2. JWT + bcrypt，密码不落明文，`get_current_user` / `get_optional_user` 双依赖设计得当。
3. 分页参数有 `Query(ge=1, le=100)` 约束，评论做了长度校验。
4. `AiProcessRecord` 表设计——把每次 AI 处理当成一条可审计记录（`params`/`input_url`/`output_url`/`api_provider`/`status`/`error_msg`），**这个设计非常专业，是你论文里"可追溯的智能处理流水线"的天然抓手，一定要用好**。

#### ❌ 问题清单

| # | 位置 | 问题 | 严重度 | 修法 |
|---|---|---|---|---|
| 1 | 全项目 | **没有文件上传接口** | 🔴 | 见 P0-1 |
| 2 | `models.py:65` | `Post.author` 关系无 `joinedload` → 每条 post 一次 `SELECT users`，N+1 仍在 | 🟡 | `options(joinedload(Post.author))` |
| 3 | `posts.py:113` | `/api/posts/map` 返回**全表**，无 `limit`、无视口 | 🔴 | 加 `min_lat/max_lat/min_lng/max_lng` + limit |
| 4 | `posts.py:146` | 每调一次详情 `view_count += 1`，且 `commit()` 整行 | 🟡 | 改为 Redis `INCR` 或异步批量刷；至少排除作者本人 |
| 5 | `posts.py:184-191` | 点赞是"查-删-插"，并发下有 race；返回不带最新计数 | 🟡 | `INSERT ... ON DUPLICATE KEY` / 捕获 `IntegrityError`；返回 `like_count` |
| 6 | `posts.py:252` | `latitude = body.latitude if body.latitude != 0.0 else post.latitude` → **永远无法清除定位** | 🟢 | 用 `Optional[float] = None` 区分"未传"和"传了 0" |
| 7 | `posts.py:99-107` | `LIKE '%q%'` 前置通配符，索引全失效 | 🟢 | 数据量小可接受；长期上 `FULLTEXT` 或 ES |
| 8 | `posts.py:274` | 级联删除依赖不存在的 FK CASCADE | 🔴 | 见 P0-4 |
| 9 | `users.py:25-48` | 又一个独立实现的 `_post_to_item`，**每条帖子 5 次 SQL**（2 次 count + 2 次 liked/favorited + 1 次 author 懒加载），比 `posts.py` 的批量版本还退化了；且漏了 `pixel_*`/`ev_value`/`gps_*` 字段 | 🟡 | 抽到 `app/services/post_service.py` 共用 |
| 10 | `users.py:124` | `[db.get(Post, f.post_id) for f in favs]` → 收藏 N 条就 N 条 SQL | 🟡 | `join` 一次查完 |
| 11 | `auth.py:37-47` | `account_id` 用 `count()` 生成，删除用户后必然撞号（10001 复用）| 🟡 | 改 `AUTO_INCREMENT` 派生，或用独立的序列表 |
| 12 | `config.py:11` | 默认密码 `123456` 硬编码在源码；`.env` 里 `JWT_SECRET` 是占位串 | 🔴 | 启动时校验 `JWT_SECRET` 不是默认值，否则拒绝启动 |
| 13 | `main.py:21-27` | `allow_origins=["*"]` + `allow_credentials=True` 是**非法组合**（浏览器会拒绝），且暴露面过大 | 🟡 | 收紧到具体域名 |
| 14 | `main.py:9-12` | `create_all` 在 import 期执行并 try/except 吞掉异常 → DB 挂了服务照样起来，然后每个请求 500 | 🟡 | 改成健康检查 `/healthz` |
| 15 | `requirements.txt` | 缺 `python-multipart`（上传必需）、`Pillow`（缩略图/EXIF 必需）| 🔴 | 补上 |
| 16 | 全项目 | **零单元测试**（`test_api.py` 是脚本不是 pytest，在 import 时就发请求）| 🔴 | 见 §5.3 |

#### 一个额外提醒：`ai.py` 记录了错误的 `elapsed` 但没用

```python
elapsed = int((time.time() - start) * 1000)   # 计算了，从不使用
```
这种"半成品痕迹"在答辩审阅代码时很扎眼，建议要么删掉，要么真用上（写进 `params`）。

---

### 3.2 数据库设计

#### ✅ 优点

- `utf8mb4` + InnoDB + 完整外键 + `UNIQUE(user_id, post_id)` 防重复点赞，规范；
- `ai_process_records` 表把 AI 处理"事件化"，是很漂亮的建模；
- 索引有 `idx_user_created`、`idx_created_at`、`idx_post_id`，覆盖了主要查询。

#### ❌ 问题

1. **字段漂移**（见 P0-4）——最严重。
2. `KEY idx_location (latitude, longitude)` 对"矩形视口查询"**几乎无用**：MySQL 只能用前缀 `latitude` 做范围，`longitude` 用不上。地图按视口查时，正确做法是：
   ```sql
   KEY idx_lat (latitude),
   KEY idx_lng (longitude)
   -- 或 MySQL 8.0.16+：
   SPATIAL INDEX idx_geo ((ST_SRID(POINT(longitude, latitude), 4326)))
   ```
3. `posts` 表在 `schema.sql` 里是 **24 列**、在 `models.py` 里是 **30 列**（漂移的 6 个字段见 P0-4）。另外 `grad_r/grad_g/grad_b` / `sun_x` / `sun_y` 这类**纯客户端渲染参数**不该进数据库主表——它们是"编辑器状态"，应该塞进 `JSON` 的 `edit_params` 字段，或者在真正导出成图后就不要了。现在等于把 UI 状态持久化成了业务字段。
4. **没有软删除**。`DELETE /api/posts/{id}` 直接物理删除，评论/点赞一起没。生产环境（和答辩时的"误删演示"）都需要 `deleted_at`。
5. **没有审核字段**。`status`（`pending/approved/rejected`）是图片社区的标配，也是你论文里"AI 内容审核"这一节的抓手。
6. `posts.num`（用户第几张作品）用 `max(num)+1` 生成，并发下会重号。加 `UNIQUE(user_id, num)` 就会发现。

---

### 3.3 Android 架构层 🔴 结构性硬伤

这是**除 AI 之外第二大问题**，也是答辩"系统设计"章节最容易被打的地方。

#### 现状

```
Composable ──直连──> ApiClient.api（Retrofit）
    │                      ▲
    └── remember{ } 状态     │
                            │
全局 object：UserManager / LikeManager / FavoriteManager / FollowManager
            ↑ 可变全局状态，被 7 个 Activity 共享
```

具体证据：

| 现象 | 代码位置 |
|---|---|
| 36 个 Kotlin 文件里 **0 个 ViewModel** | 全项目 |
| **0 个 Repository**，UI 直接调 Retrofit | `FeedScreen.kt:739` 等 20+ 处 |
| **0 个 Room / DataStore**，无任何离线缓存 | 全项目 |
| 全局可变单例 | `UserManager.kt`、`StateManager.kt` |
| 每个 Activity 各自 `LaunchedEffect` 拉数据 | `FeedScreen` / `ProfileScreen` / `MyPhotos` / `MyFavorites` … |
| 切 Tab 就丢状态 | `AppNavigation.kt:92-142` 的 `when(selectedTab)` |
| 主题色在 8 个文件里各复制一份 | `Bg/Surface/DBg/DSurface/MBg/FBg/LBg`… |

#### 由架构直接导致的 3 个可见 Bug

**(a) 切 Tab 相机参数全丢**
`AppNavigation.kt` 用 `when (selectedTab) { 1 -> CameraScreen(...) }`，切到首页再切回来，`CameraScreen` 整个 composition 被销毁重建 —— **快门/ISO/EV/滤镜/倍率全部回到 AUTO**，相机重新 bind。对一台相机 App 来说这是致命体验问题。修法：用 `HorizontalPager` + `beyondViewportPageCount`，或把参数提升到 ViewModel。

**(b) 每次回到前台都全量刷新**
`MainActivity.kt:191-199`：

```kotlin
override fun onPause() { needRefresh = true }
override fun onResume() {
    if (needRefresh && UserManager.isLoggedIn) { /* 拉 profile + following + favorites */ }
}
```

`onPause` 会在**弹权限框、切通知栏、锁屏**时都触发。结果是频繁三次网络请求。应该用 `startActivityForResult` / `ActivityResultLauncher` 精确回传"需要刷新"。

**(c) `MainActivity` 里用原生 View 追 Compose 布局**
`LiquidGlassView` 绑在整个 `ComposeView` 上，靠 Compose 回调把 `x/y/w/h` 传回 Kotlin 端手工 `layoutParams` 定位（`updateLiquidGlassPosition`）。滚动、旋转、软键盘、多窗口切换时都可能错位。**这套玻璃效果视觉上很出彩（是你的加分项），但实现路径是危险的**。建议：
- 保留视觉，但改用 Compose 原生 `graphicsLayer + RenderEffect(Blur)`（API 31+）或 `Modifier.blur()`，彻底去掉像素坐标同步；
- 若坚持用 `core` 库，至少把它封装成一个可复用的 `GlassOverlayHost`，而不是在 `MainActivity` 里散落 200 行。

#### 修复方案（4 层重构，工作量大但收益最高）

```kotlin
// 1) Repository 层 —— 唯一数据来源
class PostRepository(private val api: ApiService, private val dao: PostDao) {
    fun feed(): Flow<PagingData<Post>>           // Paging3 + RemoteMediator
    suspend fun detail(id: Long): Result<Post>
    suspend fun publish(local: Uri): Result<Post>   // 内部完成 压缩→上传→createPost
}

// 2) UseCase 层 —— 业务动作，可测试
class ToggleLikeUseCase(private val repo: PostRepository) {
    suspend operator fun invoke(postId: Long): Result<Boolean>   // 乐观更新 + 失败回滚
}

// 3) ViewModel —— 唯一状态持有者，进程重建可恢复
class FeedViewModel(private val repo: PostRepository) : ViewModel() {
    val ui: StateFlow<FeedUiState> = ...
}

// 4) UI —— 只渲染，不调网络
@Composable fun FeedScreen(vm: FeedViewModel = hiltViewModel()) {
    val state by vm.ui.collectAsStateWithLifecycle()
}
```

同时：
- 依赖注入用 **Hilt**（或手写 `AppContainer`，体量不大）；
- 本地缓存用 **Room**（`posts` / `drafts` / `agent_tasks`）；
- 分页用 **Paging3**；
- 删掉 `UserManager` / `LikeManager` / `FavoriteManager` / `FollowManager` 四个全局 object，合并进 `SessionRepository` + `InteractionRepository`。

> 如果时间紧，**不要全量重构**。最小可行改造：只引入 ViewModel + Repository 两层，先覆盖 Feed / 详情 / 相机三个页面，全局单例保留但改成 `StateFlow` 暴露。这样论文里"采用 MVVM + Repository 分层"这句话就是真的。

---

### 3.4 网络层

`server/ApiService.kt` 全 303 行，问题集中：

| # | 位置 | 问题 | 修法 |
|---|---|---|---|
| 1 | `ApiService.kt:281` | `BASE_URL = "http://10.215.180.165:3000/"` —— 硬编码局域网 IP，换网络就废 | `buildConfigField("String","BASE_URL", ...)` + `debug/release` flavor |
| 2 | `ApiService.kt:281` | 明文 HTTP + `usesCleartextTraffic="true"`（`AndroidManifest.xml`）| `res/xml/network_security_config.xml` 只对 debug 放开 |
| 3 | `ApiService.kt:153` 等 30+ 处 | token 靠 `@Header("Authorization")` 手工传 | OkHttp `Interceptor` 自动注入 |
| 4 | `ApiService.kt:186` `:210` `:208` | `searchPosts` / `getMapPosts` / `getPost` **不带 token** → 返回的 `liked`/`favorited` 永远是 false | 加了拦截器后自然解决 |
| 5 | `ApiService.kt:286-288` | `HttpLoggingInterceptor.Level.BODY` 无条件开启 → release 包会打印用户 token 和密码 | `if (BuildConfig.DEBUG) BODY else NONE` |
| 6 | 全项目 | 无统一错误处理，20 处重复的 `catch (e: HttpException) { if 401 ... }` | 封装 `ApiResult<T>` + `safeApiCall {}` |
| 7 | `ApiService.kt:256` | 无 refresh token，JWT 过期直接踢下线 | 加 refresh 或至少静默续期 |

**拦截器写法（建议直接抄走）**：

```kotlin
class AuthInterceptor(private val tokenProvider: () -> String?) : Interceptor {
    override fun intercept(chain: Interceptor.Chain): Response {
        val req = chain.request()
        val token = tokenProvider()
        val newReq = if (token.isNullOrBlank()) req
                     else req.newBuilder().header("Authorization", "Bearer $token").build()
        return chain.proceed(newReq)
    }
}
```

---

### 3.5 相机模块 `CameraScreen.kt`（1238 行）

这是全项目**技术含金量最高、也最容易拿分**的部分，但目前有 5 个实打实的 bug。

#### ✅ 做得好的

- 真的把快门/ISO/EV 通过 `Camera2CameraControl.setCaptureRequestOptions` 下发到了驱动层（`CameraScreen.kt:326-360`）—— 大部分本科生做不到这一步；
- 硬件倍率 + 数字裁切的混合变焦逻辑（`:246-260`、`:804-814`）考虑得比一般作业用心；
- 拍摄后流水线全部在 `Dispatchers.IO`，且用 `finally` 清理临时文件；
- 内存回收意识（`recycle()` 到处都有）—— 虽然有一处用错了顺序。

#### 🔴 Bug 1：EV 记录值与显示值不一致

```kotlin
// :301  显示用 13 档
val evOptions = listOf("-2.0","-1.7","-1.3","-1.0","-0.7","-0.3","0.0","+0.3","+0.7","+1.0","+1.3","+1.7","+2.0")

// :329  却把 0..12 的"下标"当成曝光补偿档位直接下发
currentCamera.cameraControl.setExposureCompensationIndex(evIndex)

// :676  记录时又换了另一套 9 档表
val snapEv = listOf("-2","-1.5","-1","-0.5","0","+0.5","+1","+1.5","+2").getOrNull(evIndex) ?: "0"
```

三处不一致：
- `setExposureCompensationIndex` 的单位是 **1 个补偿步长（通常 1/3 或 1/6 EV）**，传 0..12 意味着实际范围是 `0 ~ +4EV`（若步长 1/3），而不是你显示的 `-2 ~ +2EV`；
- 屏幕上显示 `0.0`（index=6）时，写进数据库的 `ev_value` 是 `"+0.5"`。

**修法**：统一成一个 `data class EvStep(val label: String, val index: Int)` 列表，用相机查询 `exposureState.exposureCompensationStep` 反算：

```kotlin
val step = camera.cameraInfo.exposureState.exposureCompensationStep.toFloat()
val idx = (targetEv / step).roundToInt()
    .coerceIn(range.lower, range.upper)
camera.cameraControl.setExposureCompensationIndex(idx)
// 记录时用 targetEv，而不是 index
```

#### 🔴 Bug 2：`recycle()` 之后还在读尺寸

```kotlin
// :693-710
val savedUri = saveBitmap(ctx, filtered)
if (filtered !== cropped) filtered.recycle()     // ← 先回收
if (cropped !== original) cropped.recycle()
original.recycle()
...
runSmartPipeline(
    pixelWidth = filtered.width,                  // ← 后读宽度（UB）
    pixelHeight = filtered.height,
)
```

`Bitmap.getWidth()` 在 recycle 后目前还能返回缓存的字段值，但这属于未定义行为，某些 ROM 上会抛 `IllegalStateException`。把宽高在 recycle **之前**存进局部变量即可。

#### 🔴 Bug 3：AI 参数从未被读取（"AI 自动拍摄"是空壳）

```kotlin
var aiEnabled by remember { mutableStateOf(false) }      // :159
var showAiDialog by remember { mutableStateOf(false) }   // :160
var aiEnhanceType by remember { mutableStateOf("enhance") } // :161
```

- `aiEnabled` / `showAiDialog`：**全文件仅此声明，从未被任何 UI 或逻辑读取**；
- `aiEnhanceType`：只在拍照时被塞进请求体（`:674` → `:703`），而 `enhance_type="enhance"` 在后端是 `pass`。

也就是说：**"交给 AI 自动操作"这个需求，代码里连入口都没有。** 这是 §7 要重点解决的问题。

#### 🟡 Bug 4：`ImageCapture` 没做质量配置

```kotlin
val imageCapture = remember { ImageCapture.Builder().build() }   // :143
```

缺 `setCaptureMode(CAPTURE_MODE_MAXIMIZE_QUALITY)`、缺 `ResolutionSelector`、缺 `setJpegQuality()`。项目名叫 **200MP**，但实际拿到的可能不是全分辨率。

#### 🟡 Bug 5：内存风暴

一张 4000×3000 的照片处理链路：

```
decodeFile        → 48 MB
copy(ARGB_8888)   → 48 MB（FilterProcessor.apply 里）
cropBitmap        → 最多 48 MB
addGrain 的 IntArray → 48 MB + getPixels/setPixels 两次全图遍历
────────────────────────────
峰值 ≈ 190 MB，还没算 Compose 自己的开销
```

低端机（512MB heap 上限）必 OOM。**修法**：先 `inSampleSize` 降采样到长边 2048 做特效预览/滤镜，原图只做轻量处理；或改用 `RenderScript`/`BitmapRegionDecoder` 分块。

#### 补充：「智能构图」的真实成色

`CompositionGuides()`（`:1070-1188`）四种模式本质是**静态 Canvas 网格线**：三分法、黄金分割、对角线、中心构图。加上 `LevelSensorEffect()` 的加速度计水平仪。

这**不是"智能"，是"辅助线"**。如果论文写成"智能构图"，老师问"智能在哪"会很尴尬。两条路：
1. 诚实改名"构图辅助"，另外实现真正的**构图评分**（§6.5）；
2. 或者把它升级成实时检测（ML Kit Object Detection → 判断主体是否落在三分点 → 提示"向右移动 12%"）。

---

### 3.6 图像处理 `FilterProcessor.kt`

#### 现状定性

全文 329 行，8 个滤镜，每个滤镜是 3～5 个 `ColorMatrix` 的 `postConcat`。**这是"调色预设"，不是"智能处理"。**

具体到每一处"名不副实"：

| 声称 | 实际代码 | 问题 |
|---|---|---|
| `clearFilter` 里有 `sharpen` | `:109-114` 一个轻微通道交叉矩阵 | 这是**对比度微调**，不是锐化。真正的锐化必须做 `原图 - 高斯模糊`（USM）。老师一眼能看出来 |
| `cinemaFilter` 里有 `vignette` | `:134-139` 整体乘 0.9 | 这是**全局压暗**，不是暗角。真正的暗角要 `RadialGradient` 叠加 |
| `filmFilter` 的 `addGrain` | `:310-328` 全图逐像素 `Random.nextInt` | 效果可以（真颗粒），但**性能和内存双爆炸**；而且 `java.util.Random()` 无种子 → 同一张图两次导出颗粒不同，**不可复现** |
| 8 个滤镜全部 | 固定常量 | **没有任何一张图的自适应**：夜景和雪景用同一个"通透"预置 |

#### 其他代码问题

- `apply(bitmap, style: Int)` 用**魔法数字下标**分派（`when(style) 0->...`），和 `CameraScreen.kt:270` 的 `styles` 列表靠"位置"隐式对齐。任何人往列表中间插一个滤镜，全盘错位。→ 改成 `enum class PhotoStyle(val label: String, val desc: String)`。
- 无强度/不透明度参数，用户只能"全开"。
- 单元测试为 0 —— 而 `FilterProcessor` 恰恰是**最容易做单测**的（纯 Bitmap → Bitmap）。这对论文的"测试章节"是白送的分。

#### 🔴 命名混乱（三套，全部不一致）

| 位置 | 滤镜名 |
|---|---|
| `CameraScreen.kt:270` | 日系 / 胶片 / 通透 / 电影 / 暗调 / 莱卡 / 富士 / 哈苏（8 个，中文短名）|
| `SettingsManager.kt:52` | 默认值 `"通透自然"`（**不在上面 8 个里**）|
| `ai.py:43` + `seed.sql` | 通透自然 / 冷调胶片 / 暖调复古 / 清新绿调 / **黑白极简**（5 个，又是另一套）|

答辩演示时，设置里选的"通透自然"在相机里根本找不到。**必须统一到一个 `shared/enum`（客户端 + 后端常量表）。**

另外：后端 API 标题写的是"**黑白**摄影社区 API"，`schema.sql` 注释也是"黑白摄影社区"，`PhotoData.kt` 存到 `Pictures/BlackWhite`，但 UI 上 8 个滤镜全是彩色调色，`Brand.NAME = "留白"`，`strings.xml` 里 `app_name = "MPfor200"`。

> **四套品牌名 + 一个"黑白"定位 + 一套彩色滤镜。** 这是答辩 PPT 第一页就会暴露的不一致。定一个，全线统一。

---

### 3.7 地图 / LBS

`FeedScreen.kt:890-1076`。

#### 现状
- 高德 `MapView` 用 `AndroidView` 承载，`DisposableEffect` 手动转发 `onResume/onPause/onDestroy`（这种做法是对的，✅）；
- marker 单击 → 底部 sheet 展示点位卡片（`LocalPostSheet`）；
- 隐私合规 `MapsInitializer.updatePrivacyShow/updatePrivacyAgree` 在 `MainActivity.kt:56-57` 调了（✅ 合规）。

#### 🔴 问题 1：拖动地图什么都不会发生

需求是"**拖动地图可以具体查看**"。但代码里：
- 一次性 `getMapPosts()` 拉**全表**（`posts.py:113` 无任何过滤），之后再也不请求；
- 没有 `map.setOnCameraChangeListener`；
- `LaunchedEffect(posts, ...)` 里 `map.clear()` 后全量重绘。

**结论：功能名义上存在，交互上是静态的。** 必须改成：

```kotlin
map.setOnCameraChangeListener(object : AMap.OnCameraChangeListener {
    override fun onCameraChange(position: CameraPosition?) {}

    override fun onCameraChangeFinish(position: CameraPosition?) {
        val rect = map.projection.visibleRegion.latLngBounds
        viewModel.loadInViewport(
            rect.southwest.latitude, rect.southwest.longitude,
            rect.northeast.latitude, rect.northeast.longitude
        )   // 防抖 300ms
    }
})
```

后端配套：

```python
@router.get("/map", response_model=list[MapPostResponse])
def get_map_posts(
    min_lat: float = -90, max_lat: float = 90,
    min_lng: float = -180, max_lng: float = 180,
    zoom: int = Query(10, ge=1, le=20),
    limit: int = Query(200, le=500),
    db: Session = Depends(get_db),
):
    posts = (db.query(Post)
        .filter(Post.latitude.between(min_lat, max_lat),
                Post.longitude.between(min_lng, max_lng))
        .limit(limit).all())
```

#### 🔴 问题 2：marker 不是"照片"

需求是"**地图上看见其他用户发的照片**"。现在：

```kotlin
MarkerOptions().position(pos).title(...)   // :1021
```

用的是**默认红色水滴图标**。应该改成缩略图 marker：

```kotlin
MarkerOptions()
    .position(pos)
    .icon(BitmapDescriptorFactory.fromBitmap(thumbBitmap))   // 圆形裁切的 48dp 缩略图
    .anchor(0.5f, 0.5f)
```

#### 🟡 问题 3：两个 `LaunchedEffect` 抢相机

```kotlin
// :903   初始选中第一条
selectedPost = mapPosts.firstOrNull()
// :992   选了就 zoom 到 12 级
map.animateCamera(...newLatLngZoom(..., 12f))
// :1030  同时又说：把全部 marker 缩放进屏幕
map.animateCamera(...newLatLngBounds(bounds, 80))
```

两个动画互相打断，用户看到的是镜头乱跳。**删掉 `:903` 那行**即可。

#### 🟡 问题 4：无聚合

20 个点以上就会糊成一团。高德提供 `ClusterOverlay`。

#### 🟢 问题 5：`latest.integration`

`app/build.gradle.kts`：

```kotlin
implementation("com.amap.api:3dmap-location-search:latest.integration")
```

**每次构建都可能拉到不同版本**，换台电脑编译结果可能不同，甚至编译失败。必须钉死版本号（如 `10.0.7`）。这句话在答辩"工程规范性"里是要扣分的。

---

### 3.8 社交 Feed / 详情 / 评论

#### 🔴 无分页、无刷新、无缓存

```kotlin
// FeedScreen.kt:739
posts = ApiClient.api.getPosts(token = ...)    // 默认 page=1, limit=20，只调一次
```

- 没有加载更多，第 21 张之后的图永远看不到；
- 没有下拉刷新；
- 没有错误态 UI（失败只 Toast，然后渲染空列表）；
- `var posts by remember` → **切 Tab 再回来，从头重新拉**。

#### 🔴 `isFollowed` 永远是 false

```kotlin
// FeedPostDetailActivity.kt:110
var isFollowed by remember { mutableStateOf(false) }   // 初始 false
```

而 `PostItem` 里**根本没有 `followed` 字段**，后端也不返回。所以：
- 你已经关注了某位作者，再点进他的作品，按钮显示"关注"；
- 点一下会调 `toggleFollow` → 后端执行的是**取消关注** → 返回 `followed: false` → 按钮还是"关注"。

**这是一个用户能直接感知到的逻辑错误。** 修法：`PostItem` 加 `followed: bool`，`_batch_counts` 里一并批量查。

#### 🔴 评论后计数不更新

`FeedPostDetailActivity.kt:379` 只把评论插进本地列表，`comment_count` 不变。

#### 🔴 编辑后父页面不刷新

`FeedPostDetailActivity.kt:428` 编辑成功直接 `onBack()`（`finish()`），前面的 Feed 不会重新加载 —— 用户看到的还是旧文案。

#### 🟡 AI 聊天靠"下标奇偶"猜谁说的话

```kotlin
// FeedScreen.kt:1409
val isUser = index >= 2 && index % 2 == 0
```

只要中途插入一条错误提示（`:1460`、`:1474` 都会插），整个气泡左右就全反了。改成 `data class ChatMessage(val text: String, val role: Role)`。

#### 🟡 死代码

`FeedScreen.kt:437-726`：`FeedPost` data class + `demoPosts` 14 条假数据，**共 290 行，全项目 0 引用**。删掉。

#### 🟡 `post.id.toInt()`

```kotlin
onPostClick = { post -> onOpenPost(post.id.toInt()) }   // :146
```

`posts.id` 是 `BIGINT`，`toInt()` 在 id > 21 亿时溢出成负数。虽然实际不会到，但 `FeedPostDetailActivity.EXTRA_POST_ID` 改用 `Long` 是零成本的正確做法。

---

### 3.9 UI / 主题 / 工程规范

| # | 问题 | 位置 | 修法 |
|---|---|---|---|
| 1 | 主题色在 **8 个文件**里各复制一份常量（`Bg/Surface/DBg/DSurface/MBg/FBg/LBg`…）| 各 Activity | 统一到 `ui/theme/LiquidColors.kt`，删掉私有的 |
| 2 | 有两套并行主题：`MaterialTheme` 一套、私有常量一套。`AppTheme.WHITE` 分支下所有页面仍是硬编码深色 → **浅色模式完全不可用** | `LiquidTheme.kt:99` | 要么删除浅色分支，要么真正做令牌化 |
| 3 | 模板残留 | `ui/theme/Color.kt`（Purple80 等 6 个）| 删 |
| 4 | 死代码 | `GlassEffect.kt`（`liquidGlass` modifier 无人调用）、`LiquidGlassTest.kt`（测试函数留在 main）、`CamGrain()`（未调用）| 删或移到 `debug` source set |
| 5 | `GlassEffect.kt` 用了 API 33+ 的 `RuntimeShader`，**没有版本守卫**，minSdk=28 会在类加载时炸 | `GlassEffect.kt:66` | 加 `Build.VERSION.SDK_INT >= 33` 判断（目前因为是死代码才没炸）|
| 6 | 启动白屏闪烁 | `themes.xml`：`parent="android:Theme.Material.Light.NoActionBar"` | 改 `Theme.Material.NoActionBar` + `android:windowBackground=#050505` |
| 7 | API 28 上存图会失败 | `CameraScreen.kt:888` 直接 `contentResolver.insert(MediaStore...)`，但 manifest **没有** `WRITE_EXTERNAL_STORAGE`（minSdk=28）| 加 `maxSdkVersion="28"` 的写权限 + 运行时申请 |
| 8 | 没有 `FileProvider` | manifest | 分享/裁剪/上传都要用 |
| 9 | 没有前台服务 / WorkManager | manifest | Agent 长任务必须要有，否则切后台就被杀 |
| 10 | 没有 `network_security_config.xml` | manifest，`usesCleartextTraffic="true"` | 见 §3.4 |
| 11 | 应用名 `MPfor200`，品牌 `留白`，API 叫"黑白摄影社区" | `strings.xml` / `Brand.kt` / `main.py:15` | 三合一 |
| 12 | `local.properties`、`build/`、`.gradle/`、`.venv/` 全被打进 rar（124MB 里 90% 是垃圾）| 压缩包 | 加 `.gitignore` 并重新打包，交付物应该 < 15MB |
| 13 | **没有 README** | 根目录 | 必须有，见 §8.4 |
| 14 | 硬编码密钥 | `AndroidManifest.xml` 高德 key；`config.py:11` DB 密码 | 至少写进 `local.properties` / `.env` 并说明 |

---

## 4. 完整 Bug 清单（可直接当 issue 列表用）

| # | 文件:行 | 严重度 | 描述 |
|---|---|---|---|
| 1 | `schema.sql` vs `models.py` | 🔴 | 缺 5 个字段，SQL 建库后 `/api/posts` 必 500 |
| 2 | `CameraScreen.kt:699` | 🔴 | `content://` 当 image_url 上传，跨设备不可见 |
| 3 | `ai.py:50-71` | 🔴 | enhance 空实现，原样返回入参 |
| 4 | `ai.py:33-47` | 🔴 | "Agent"是 if-else 关键词匹配 |
| 5 | `ai.py:101` | 🟡 | `hash(str)` 随机化，文案不可复现 |
| 6 | `CameraScreen.kt:301/329/676` | 🔴 | EV 三套映射，显示值与入库值不一致 |
| 7 | `CameraScreen.kt:693-710` | 🟡 | recycle 后读 width/height |
| 8 | `CameraScreen.kt:159-161` | 🔴 | `aiEnabled`/`showAiDialog` 声明后从未使用 |
| 9 | `CameraScreen.kt:143` | 🟡 | ImageCapture 未配 MAXIMIZE_QUALITY / Resolution |
| 10 | `FilterProcessor.kt:310` | 🟡 | 全图 grain，内存与耗时爆炸，且不可复现 |
| 11 | `FilterProcessor.kt:109/134` | 🟡 | `sharpen`/`vignette` 名不副实 |
| 12 | `FeedScreen.kt:903` + `:992` + `:1030` | 🟡 | 三个相机动画互相打架 |
| 13 | `FeedScreen.kt` 全文 | 🔴 | 地图无视口查询、无聚合、marker 无缩略图 |
| 14 | `FeedScreen.kt:1409` | 🟡 | 聊天靠下标奇偶判身份 |
| 15 | `FeedScreen.kt:437-726` | 🟢 | 290 行死代码 |
| 16 | `FeedPostDetailActivity.kt:110` | 🔴 | `isFollowed` 恒为 false，关注按钮逻辑反转 |
| 17 | `FeedPostDetailActivity.kt:379` | 🟡 | 评论后 comment_count 不更新 |
| 18 | `FeedPostDetailActivity.kt:428` | 🟡 | 编辑后父列表不刷新 |
| 19 | `posts.py:113` | 🔴 | map 接口全表返回 |
| 20 | `posts.py:274` | 🔴 | 级联删除依赖不存在的 FK CASCADE |
| 21 | `posts.py:252` | 🟢 | 无法清除定位 |
| 22 | `users.py:25` | 🟡 | 重复实现 + 逐条 6 次查询 |
| 23 | `auth.py:37` | 🟡 | account_id 用 count 生成，删用户后撞号 |
| 24 | `ApiService.kt:281` | 🔴 | 硬编码 IP + 明文 HTTP |
| 25 | `ApiService.kt:286` | 🟡 | BODY 日志在 release 也开 |
| 26 | `ApiService.kt:186/210` | 🟡 | 搜索/地图接口不带 token |
| 27 | `app/build.gradle.kts` | 🟡 | `latest.integration` 版本不可复现 |
| 28 | `themes.xml` | 🟡 | Light 主题导致启动白闪 |
| 29 | `AndroidManifest.xml` | 🟡 | 缺 WRITE_EXTERNAL_STORAGE(≤28) / FileProvider / 前台服务 |
| 30 | `requirements.txt` | 🔴 | 缺 python-multipart / Pillow |
| 31 | 全项目 | 🔴 | 零单元测试 |
| 32 | 全项目 | 🔴 | 零 README / 零架构文档 |

---

## 5. 综合评分

| 维度 | 得分（10 分制）| 说明 |
|---|---:|---|
| UI / 视觉设计 | **8.5** | 黑色极简 + 液态玻璃，完成度超过大多数本科毕设，是明显的加分项 |
| 交互完整性（社交闭环）| **7.0** | 功能都在，但缺分页/刷新/关注态/错误态 |
| 工程规范 | **4.5** | 无测试、无 README、硬编码密钥/IP、版本不锁、死代码多 |
| 架构设计 | **3.5** | 无 ViewModel/Repository/Room/DI，全局单例 + UI 直连网络 |
| 后端实现 | **6.5** | 选型与建模专业，但 schema 漂移、空实现、无测试 |
| 相机能力 | **6.5** | 专业参数真的下发了，但质量配置和内存处理不到位 |
| **数字图像智能处理** | **2.0** | 静态色彩矩阵，无分析、无模型、无自适应、超分完全缺失 |
| **智能 Agent** | **1.5** | 关键词匹配 + 模板文案，无编排、无工具、无状态机 |
| **与课题的契合度** | **2.5** | 标题两个核心词都还没落地 |

**加权总结：作为一个"摄影社区 App"能打 7 分；作为一个"智能图像处理 + 智能 Agent"的毕设，目前只能打 3 分。**

差距不在工作量，而在**方向**——你花了大量精力在 UI 和社交流程上（这没错），但课题真正考察的那两块还停在占位符阶段。

**接下来的每一小时，都应该优先投给 §6 和 §7。**

---

## 6. 「数字图像智能处理」的正确做法

### 6.0 核心思路：把"预设"换成"分析 → 决策 → 处理 → 评估"的闭环

你现在的处理是：

```
[固定矩阵] → 输出
```

要变成：

```
输入图像
  ↓
① 图像分析（Analysis）   ← 这一步是"智能"的来源
   直方图 / 亮度 / 对比度 / 色温 / 噪声估计 / 清晰度 / 显著性 / 场景分类
  ↓
② 参数决策（Decision）
   规则引擎 + 美学模型打分，选出最优参数组合
  ↓
③ 图像处理（Processing）
   曝光校正 → 白平衡 → 局部对比度 → 锐化 → 降噪 → 风格映射 → 超分
  ↓
④ 质量评估（Evaluation）   ← 这一步是"论文数据"的来源
   PSNR / SSIM / 美学分 / 噪声方差 / 耗时对比表
```

**①和④是新东西，也是答辩时能讲的东西。** ③里你已经有一半了。

### 6.1 一级：纯手写传统 CV（零模型依赖，1 周可完成，最容易讲清楚）

> 强烈建议先做这一层。理由：不引入模型、包体不变、逻辑可逐行解释、效果对比图极其直观、可以画"处理前后直方图"。

#### (a) 直方图分析与自动曝光校正

```kotlin
data class ImageStats(
    val meanLuma: Float,        // 平均亮度 0..1
    val p2: Float, val p98: Float,  // 2% / 98% 分位（用于自动色阶）
    val contrast: Float,        // 标准差
    val rMean: Float, val gMean: Float, val bMean: Float,  // 色温倾向
    val sharpness: Float,       // Laplacian 方差
    val noiseLevel: Float       // 平坦区域高频残差
)

fun analyze(src: Bitmap): ImageStats      // 降采样到 512 长边后统计，<20ms
```

有了它，就可以做**真正的自动调整**：

```kotlin
// 自动色阶：把 [p2, p98] 拉伸到 [0, 255]
val scale = 255f / (p98 - p2)
// 自动白平衡（灰度世界假设）
val gray = (rMean + gMean + bMean) / 3f
val rGain = gray / rMean; val gGain = gray / gMean; val bGain = gray / bMean
```

**这比 ColorMatrix 强在哪里？** 同一组参数，夜景图会被提亮、雪景图会被压暗、偏黄的白炽灯图会被校正——**这就是"自适应"，就是"智能"**。答辩现场拿三张不同类型的照片跑一遍，对比出图，说服力极强。

#### (b) 直方图匹配（Histogram Matching）—— 我建议把这个当成**论文创新点之一**

传统"滤镜"是套一个固定 LUT。**直方图匹配是让"你的照片"的色调分布向"参考风格图"靠拢**：

```kotlin
fun matchHistogram(src: Bitmap, reference: Bitmap, strength: Float = 0.7f): Bitmap
// 1. 分别计算 src / reference 的 CDF（按亮度通道，或 RGB 三通道分别）
// 2. 对每个像素亮度 v：映射到 reference 中 CDF 最接近的位置
// 3. 按 strength 与原图线性插值，保证不过度
```

优点：
- 实现简单（O(n + 256)），纯 Kotlin 半小时能写完；
- 效果显著且**可解释**："你的照片和安塞尔·亚当斯的雪景构图，影调分布差距是 XX"；
- 可以做成"**风格参考图**"功能：用户上传/选择一张参考照片，系统把出片调向它；
- 论文里可以写"基于 CDF 匹配的摄影风格迁移"，比"智能滤镜"值钱得多。

#### (c) 真正的锐化（USM）和暗角

```kotlin
// USM: result = original + amount * (original - gaussian(original))
fun unsharpMask(src: Bitmap, radius: Float = 1.5f, amount: Float = 0.8f): Bitmap
// 用 RenderScript / 快速方框模糊（可分离，O(n)）做高斯近似

// 真暗角
fun drawVignette(canvas: Canvas, w: Int, h: Int, strength: Float) {
    val shader = RadialGradient(w/2f, h/2f, max(w,h)*0.75f,
        intArrayOf(Color.TRANSPARENT, Color.argb((strength*255).toInt(), 0,0,0)),
        floatArrayOf(0.55f, 1f), Shader.TileMode.CLAMP)
    canvas.drawRect(0f,0f,w.toFloat(),h.toFloat(), Paint().apply { this.shader = shader })
}
```

#### (d) 局部对比度（CLAHE）

分块（8×8 tiles）算直方图 → 裁剪超出 `clipLimit` 的 bin → 重新分配 → 双线性插值。约 120 行。效果在大光比场景（逆光、室内外）极其惊艳，**也是"自动 HDR"的基础**。

#### (e) 双边滤波 / 导向滤波降噪

导向滤波（Guided Filter）公式只有几行，效果接近双边但快得多，特别适合"磨皮 + 保边"。

### 6.2 二级：端侧深度学习（TFLite / ML Kit，2～3 周）

这一层决定你能不能理直气壮地说"AI"。

| 能力 | 推荐方案 | 包体 | 难度 | 论文价值 |
|---|---|---|---|---|
| **场景/内容识别** → 自动选滤镜 | **ML Kit Image Labeling**（离线，内置）| ~2MB | ★☆☆ | 中 |
| **主体分割** → 背景虚化 / 主体提亮 | **ML Kit Subject Segmentation**（Android 官方，离线）| ~4MB | ★★☆ | 高 |
| **美学评分** → 自动选最优构图/曝光 | MobileNetV2/V3 微调 + 回归头，转 TFLite | ~5MB | ★★★ | **很高** |
| **超分辨率** → 真正实现"优化分辨率" | ESPCN / FSRCNN（<1MB）TFLite | <1MB | ★★☆ | **很高** |
| **风格迁移** | 见 §6.3 | 1～3MB | ★★★ | 高 |
| **人脸检测** → 人像优化 | ML Kit Face Detection | ~1MB | ★☆☆ | 中 |

> 全部可以 **离线跑**，不上传用户照片——这一点写进论文的"隐私保护"章节，是很好的加分点。

### 6.3 端侧超分（"优化分辨率"的正解）

这是课题描述里明确要求、目前 0 实现的部分。**两层都做，成本很低：**

**第一层（保底，1 天，纯 Kotlin）**：Lanczos3 重采样 + USM 锐化 + 轻微降噪。虽然不能"无中生有"细节，但确实提升观感，且能生成"2× 输出"用于对比实验。

**第二层（加分，3～5 天）**：ESPCN 超分模型

```
输入: 低分辨率 Y 通道 (H×W)
网络: Conv(5×5, 64) → Conv(3×3, 32) → Conv(3×3, 3²) → PixelShuffle(3) → 输出 3H×3W
参数量: ~20K，模型文件 ~80KB
推理: TFLite GPU delegate，1080p 输入约 200~400ms
```

训练数据：DIV2K / Flickr2K 的子集，**只需在自己的照片集合上微调 10～20 个 epoch**（甚至可以直接用公开的 ESPCN weight）。

**实验设计（论文里有这个就是完整的一节）**：

| 方法 | PSNR(dB)↑ | SSIM↑ | 耗时(ms)↓ | 主观评分 |
|---|---:|---:|---:|---:|
| 双线性 | 26.1 | 0.78 | 12 | 2.1/5 |
| Bicubic | 27.3 | 0.82 | 18 | 2.8/5 |
| Lanczos3 + USM（本文改进）| 27.9 | 0.84 | 25 | 3.4/5 |
| ESPCN（本文）| **29.6** | **0.89** | 310 | **4.2/5** |

**这张表就是你的核心成果。** 现在你连一行都没有。

### 6.4 三级：云端大模型（1 周，效果最"惊艳"，但要兜底）

| 需求 | 推荐 | 备注 |
|---|---|---|
| 看图写文案 | **通义千问 VL**(`qwen-vl-max`) 或 **GLM-4V** | DashScope 有 OpenAI 兼容接口，改 `base_url` 即可 |
| 图像增强/消除/扩图 | 通义万相 / 即梦 | 你 `SettingsManager.jimengApiKey` 已经预留了位置 |
| 构图点评 | 任意 VLM | 一次调用，返回 JSON |

**关键原则：云端是"锦上添花"，不是"生命线"。**

```kotlin
// 必须是这个结构，否则现场断网就完蛋
suspend fun generateCaption(img: Bitmap): String = runCatching {
    remoteVisionCaption(img)                 // 云端 VLM
}.getOrElse {
    localCaptionFromExif(exif, location, style)  // 本地兜底：EXIF + 场景标签 + 模板
}
```

### 6.5 全景：处理流水线的最终形态

```
┌────────────────────────────────────────────────────────────┐
│  拍摄（CAMERA）                                             │
│  · 手动：快门/ISO/EV/白平衡/对焦  → Camera2 CaptureRequest  │
│  · 自动：AE/AF/AWB 采样 → 场景识别 → 推荐参数               │
└──────────────────────────┬─────────────────────────────────┘
                           ▼
┌────────────────────────────────────────────────────────────┐
│  分析（ANALYZE）   —— 论文第 4.1 节                          │
│  ImageStats：亮度分布 / 对比度 / 色偏 / 噪声 / 清晰度        │
│  SceneTag：夜景 / 人像 / 风景 / 微距 / 逆光（ML Kit）        │
│  AestheticScore：0～100（TFLite NIMA）                       │
└──────────────────────────┬─────────────────────────────────┘
                           ▼
┌────────────────────────────────────────────────────────────┐
│  决策（DECIDE）     —— 论文第 4.2 节  ★创新点★              │
│  Rule Engine：低亮度 → 提曝光；高噪声 → 强降噪；偏黄 → 白平衡 │
│  Aesthetic Model：在候选参数组合中选美学分最高的一组          │
│  → 输出可解释的 EditPlan（JSON）                            │
└──────────────────────────┬─────────────────────────────────┘
                           ▼
┌────────────────────────────────────────────────────────────┐
│  处理（PROCESS）                                            │
│  自动色阶 → 白平衡 → CLAHE → 降噪 → USM → 风格映射 → 超分   │
│  每一步都记录 before/after 指标                             │
└──────────────────────────┬─────────────────────────────────┘
                           ▼
┌────────────────────────────────────────────────────────────┐
│  评估（EVALUATE）   —— 论文第 5 章（实验）                    │
│  Δ美学分 / Δ清晰度 / Δ色偏 / 耗时 / 用户主观打分（问卷）      │
└────────────────────────────────────────────────────────────┘
```

---

## 7. 「智能 Agent」的正确做法

### 7.1 先明确：Agent ≠ 聊天框

现在的问题是，你把"智能 Agent"理解成了一个"能对话的 AI 助手"。这是**最容易做也最不值钱**的理解——市面上一堆 App 都有对话框。

你的课题真正有价值、且你已经想清楚了的那部分是：

> **"用户可以让 Agent 实现「拍摄 → 修图 → 叠加滤镜 → 优化分辨率 → 匹配文案 → 自动上传」的智能处理过程。"**

**这是一个任务型 Agent（Task-oriented Agent），不是对话型。** 它的核心不是"聊得好"，是"**能把 6 个步骤可靠、可观测、可中断、可回滚地跑完**"。

论文里请这样定义：

> 本文实现的移动端摄影 Agent 是一个**受限领域内的任务型智能体**，采用「LLM 决策 + 确定性工具执行」的混合架构。Agent 负责感知（图像分析）、规划（生成处理计划）与反思（结果评估与重试）；所有像素级操作由本地确定性工具完成，保证结果可复现、过程可审计。

这句话一出来，层次就上去了。

### 7.2 架构设计

```
┌──────────────────────────────────────────────────────────────┐
│                        AgentOrchestrator                      │
│  ┌────────────┐  ┌────────────┐  ┌────────────┐  ┌─────────┐ │
│  │  Planner   │→ │  Executor  │→ │  Verifier  │→ │Reflector│ │
│  │ (LLM/规则) │  │ (Tool 调用)│  │ (指标校验) │  │(重试/回退)│ │
│  └────────────┘  └────────────┘  └────────────┘  └─────────┘ │
└───────────┬──────────────────────────────────┬───────────────┘
            ▼                                  ▼
   ┌─────────────────┐              ┌───────────────────┐
   │   ToolRegistry  │              │  TaskStateMachine │
   │  analyze_image  │              │  + Room 持久化     │
   │  denoise        │              │  + 断点续跑        │
   │  apply_filter   │              │  + 可回滚          │
   │  upscale        │              └───────────────────┘
   │  gen_caption    │
   │  upload         │              ┌───────────────────┐
   │  publish        │              │   AgentTimeline   │
   └─────────────────┘              │   (Compose UI)    │
                                    └───────────────────┘
```

### 7.3 状态机（这是论文流程图的那张图）

```kotlin
sealed interface AgentState {
    data object Idle : AgentState
    data class Capturing(val attempt: Int) : AgentState
    data class Analyzing(val progress: Float) : AgentState
    data class Planning(val plan: EditPlan?) : AgentState
    data class Executing(val stepIndex: Int, val step: AgentStep, val progress: Float) : AgentState
    data class Verifying(val step: AgentStep, val passed: Boolean, val metrics: StepMetrics) : AgentState
    data class AwaitingHuman(val reason: String, val draft: AgentDraft) : AgentState  // ← 人工确认点
    data class Publishing(val draft: AgentDraft) : AgentState
    data class Done(val postId: Long, val report: AgentReport) : AgentState
    data class Failed(val at: AgentStep, val error: Throwable, val retryable: Boolean) : AgentState
    data object Cancelled : AgentState
}
```

**`AwaitingHuman` 是这张图里最重要的一个状态。**

"自动上传"如果全自动，用户会害怕（发错图、文案不合适）。正确做法是：

```
Agent 跑完 1~5 步 → 停在 AwaitingHuman，展示【九宫格对比图 + 生成的文案 + 一键发布】
                             ↓
               用户点「就这么发」/「换个文案」/「调一下亮度」/「放弃」
```

这在论文里叫 **Human-in-the-loop（人在回路）**，是当前 Agent 研究的主流范式之一。**讲这个比讲"全自动"高级得多，而且实现更简单。**

### 7.4 Tool 抽象（核心代码骨架，可以直接用）

```kotlin
interface AgentTool {
    val id: String
    val description: String                 // 给 LLM 看的自然语言描述
    val inputSchema: String                 // JSON Schema
    suspend fun run(ctx: ToolContext, input: JsonObject): ToolResult
}

sealed interface ToolResult {
    data class Ok(val output: JsonObject, val metrics: StepMetrics) : ToolResult
    data class Err(val message: String, val retryable: Boolean) : ToolResult
}

data class StepMetrics(
    val durationMs: Long,
    val lumaDelta: Float = 0f,
    val sharpnessDelta: Float = 0f,
    val aestheticDelta: Float = 0f,
    val psnr: Float? = null,
)
```

**已注册工具列表（这就是你论文的"Agent 能力表"）**：

| tool id | 输入 | 输出 | 底层实现 |
|---|---|---|---|
| `analyze_image` | `{uri}` | `{stats, scene, aesthetic}` | §6.1(a) + ML Kit |
| `auto_exposure` | `{uri, target_luma}` | `{uri, delta}` | 直方图拉伸 |
| `auto_white_balance` | `{uri}` | `{uri, gains}` | 灰度世界 |
| `apply_filter` | `{uri, style, strength}` | `{uri}` | `FilterProcessor`（改造后）|
| `match_style` | `{uri, ref_uri, strength}` | `{uri}` | 直方图匹配 ★ |
| `denoise` | `{uri, level}` | `{uri}` | 导向滤波 |
| `sharpen` | `{uri, amount}` | `{uri}` | USM ★ |
| `upscale` | `{uri, scale}` | `{uri, w, h}` | ESPCN TFLite ★ |
| `gen_caption` | `{uri, scene, location}` | `{caption, alt[]}` | VLM + 本地兜底 |
| `upload` | `{uri}` | `{url, thumb_url}` | `/api/upload` |
| `publish` | `{url, caption, exif, geo}` | `{post_id}` | `/api/posts` |

### 7.5 LLM 只做三件事

```kotlin
// ① 规划：把"意图 + 图像分析结果"变成结构化计划
suspend fun plan(intent: String, stats: ImageStats, scene: SceneTag): EditPlan

// ② 文案：看着图写字（多模态）
suspend fun caption(img: Bitmap, scene: SceneTag, geo: String?, style: String): List<String>

// ③ 反思：某步指标没达标时，给出修复建议
suspend fun reflect(step: AgentStep, metrics: StepMetrics, error: String?): RepairHint
```

**规划阶段的 prompt 设计（关键）**：

```
你是移动端摄影处理规划器。给定图片当前状态，输出一个 JSON 处理计划。

图像状态:
  meanLuma={0.31}, contrast={0.18}, colorCast={r:1.12,g:1.00,b:0.87}
  sharpness={142}, noise={0.09}, scene={night_city}, aesthetic={58}

可用工具（只允许使用这些）：
  auto_exposure, auto_white_balance, denoise, sharpen, upscale,
  apply_filter(style ∈ {通透,胶片,电影,莱卡,富士,哈苏,暗调,日系}),
  match_style, gen_caption

约束：
  1. 步骤 3~6 个；2. upscale 必须放最后（在 sharpen 之后）；
  3. 每个步骤必须写明 reason（用于向用户解释）。

输出 JSON: {"steps":[{"tool":"...","args":{...},"reason":"..."}], "expected": "一句话预期效果"}
```

**注意**：`reason` 字段不是给程序用的，是**给你答辩用的**——UI 时间线上可以显示"为什么做这一步"，用户信任感直接拉满，也让 Agent 显得"有思考"。

### 7.6 Agent UI（这是你答辩时的杀手镜头）

```
┌─────────────────────────────────────┐
│ ← Agent 正在为你处理                  │
│                                      │
│  📷 拍摄完成          0.8s    ✓      │
│  🔍 分析画面          0.2s    ✓      │
│     夜景 · 亮度偏低 · 轻微偏黄        │
│  🤔 规划处理方案      1.1s    ✓      │
│     "检测到夜景高噪点，优先降噪再    │
│      锐化，最后套用电影色调"          │
│  🧹 降噪              0.6s    ✓      │
│     噪声 0.09 → 0.03                 │
│  🎨 应用「电影」滤镜   0.4s    ✓      │
│  🔍 锐化              0.3s    ✓      │
│     清晰度 142 → 218                 │
│  ⬆️ 超分 2×           1.2s    ✓      │
│     1920×1440 → 3840×2880            │
│  ✍️ 生成文案          2.3s    ✓      │
│     「霓虹在雨里化开…」  [换一个]     │
│  ⏸ 等待你的确认                      │
│  ┌──────────┬──────────┬─────────┐  │
│  │ 原图 | 成品 │ 就这么发 │ 重新处理 │  │
│  └──────────┴──────────┴─────────┘  │
└─────────────────────────────────────┘
```

**这个界面的信息量，比 10 页 PPT 都有说服力。** 老师会问"这是你做的？"——是的，而且每一条耗时和指标都是真实测出来的。

配套：
- 任务用 **Room** 持久化，杀进程后能恢复；
- 长任务用 **WorkManager** + 前台通知；
- 每一步产出的中间图存 `cacheDir/agent/{taskId}/{step}/`，可回滚到任意一步（"重做这一步"）。

### 7.7 一个必须补的"能力在地图上"的 Agent 分支

你现在的地图只是一个浏览页。可以顺手加一个小 Agent 能力：**打卡路线推荐**

> "根据你当前位置，找出附近 3km 内他人拍摄过的高分照片点，规划一条步行打卡路线。"

这个只需要：
- 后端加一个 `/api/posts/nearby?lat=&lng=&radius=`；
- 客户端用距离排序 + 简单 TSP 近似（最近邻）排序；
- 地图画 polyline。

工作量不到 2 天，但让"地图"和"Agent"两条线打通了，论文的"系统完整性"直接上一个台阶。

---

## 8. 实施路线（按剩余时间给两套方案）

### 8.1 方案 A：全量改造（6 周，目标"优秀"）

| 周 | 里程碑 | 交付物 | 验收标准 |
|---|---|---|---|
| **W1** | 止血：P0-1 / P0-4 | 上传接口 + 缩略图 + schema 对齐 + Alembic | 两台手机跨设备能看到彼此的图 |
| **W2** | 架构重构：ViewModel + Repository + Room + Hilt | 分层骨架，Feed/详情两页迁移完成 | 切 Tab 不丢状态，有离线缓存 |
| **W3** | 智能处理 I：图像分析 + 自动算法 | `ImageAnalyzer` + 自动色阶/白平衡/CLAHE/USM/真暗角 | 三张不同照片自动出三种不同参数，附前后直方图 |
| **W4** | 智能处理 II：超分 + 风格匹配 | ESPCN TFLite + 直方图匹配 + 美学评分 | PSNR/SSIM 对比表，2× 超分 demo |
| **W5** | Agent：状态机 + 工具集 + LLM + 时间线 UI | `AgentOrchestrator` + 11 个 Tool + AgentTimeline | 一键跑完 6 步，可在 AwaitingHuman 停下 |
| **W6** | 打磨：地图视口/聚合/缩略图 marker、关注态、分页、测试、README、论文图表 | 完整交付 | 单测覆盖 > 40%，README 一页能跑起来 |

### 8.2 方案 B：最小可行（3 周，目标"良好"，保命优先）

只做 4 件事，其余全部删繁就简：

| 周 | 做什么 |
|---|---|
| **W1** | ① 图片上传 + 缩略图（否则整个项目是假的）<br>② schema 对齐（否则建库就崩）<br>③ EV bug + recycle bug + isFollowed bug（3 个一眼可见的错） |
| **W2** | ④ 图像分析 + 自动曝光/白平衡 + 真 USM + 真暗角（**让"智能处理"名副其实**）<br>⑤ 超分：先做 Lanczos3 + USM，能出 2× 图就有对比表 |
| **W3** | ⑥ Agent 状态机 + 5 个核心 Tool（analyze / filter / upscale / caption / publish）+ 时间线 UI<br>⑦ README + 架构图 + 必答题准备 |

> 方案 B 也能拿到一个能自圆其说的毕设：**"分析-决策-处理-评估"闭环 + 任务型 Agent**，两个关键词都真实落地了。

### 8.3 优先级矩阵（如果只有一周）

```
                 效果大 ←──────────────→ 效果小
工作量小  │  ① 图片上传          │  ④ 关卡：EV/recycle 修复  │
          │  ② schema 对齐       │  ⑤ 删死代码              │
          │  ③ 真 USM + 真暗角   │                          │
          ├─────────────────────┼──────────────────────────┤
工作量大  │  ⑥ 图像分析+自适应    │  ⑧ 全量 MVVM 重构        │
          │  ⑦ Agent 状态机+时间线 │  ⑨ 地图聚合             │
```

**先做第 ① ② ③ 象限（4 天内可清空），再挑 ⑥ 或 ⑦ 做一个深挖。** 千万别去碰 ⑧。

### 8.4 README 必须有（这是"工程规范"分）

一份合格 README 的目录：

```markdown
# 留白 · 基于数字图像智能处理与智能 Agent 的摄影社区 App

## 1. 项目简介与创新点
## 2. 系统架构图（客户端 / 服务端 / AI 流水线）
## 3. 技术栈与版本
## 4. 快速开始
   ### 4.1 后端（MySQL 8 + Python 3.11）
   ### 4.2 Android（JDK 17 + AGP 9.x + SDK 36）
   ### 4.3 配置文件（.env / local.properties / 高德 Key）
## 5. 数据库设计（E-R 图 + 表说明）
## 6. API 文档（或指向 /docs）
## 7. Agent 工作流程（时序图）
## 8. 图像处理算法说明
## 9. 测试与实验结果
## 10. 已知问题与后续工作
```

---

## 9. 答辩必答题（提前准备好答案）

这些问题大概率会被问到，按现在的代码状态，有一半答不上来：

**Q1. 你的"智能"体现在哪？**
> 现在只能答"滤镜"。必须有：图像分析 → 参数决策 → 效果评估 的闭环。准备 3 组前后对比图 + 一张直方图对比。

**Q2. 为什么不用现成的美图 SDK / 滤镜库？**
> 要答得出来："我们用 ColorMatrix 做基础调色，但差异化在自适应决策，不是预设套用。"

**Q3. 你的 Agent 和 ChatGPT 有什么区别？**
> 关键答案：**"我们的 Agent 有工具调用和状态机，能操作真实设备（相机、相册、网络），并且有失败重试与人机协同确认。纯对话模型做不到这些。"** 这个答案必须能流利说出来。

**Q4. 超分是怎么做的？PSNR 多少？**
> 现在答不出来。做完 §6.3 就有表了。

**Q5. 数据存哪？用户上传的图存在哪？**
> 现在答不出来（因为根本没有上传）。做完 P0-1 后答：本地 `/static/uploads`，生产环境换 OSS。

**Q6. 并发点赞会不会重复？**
> 有 `UNIQUE(user_id, post_id)`，但接口是"先查再插"，要能说出竞态窗口和 `IntegrityError` 捕获方案。

**Q7. App 崩溃率 / 冷启动时间 / 内存峰值是多少？**
> 现在没有数据。建议装个 Firebase Crashlytics 或至少用 Android Studio Profiler 抓一组数（滤镜处理内存峰值、超分耗时）。

**Q8. 测试覆盖率多少？**
> 现在是 0。至少给 `FilterProcessor`、`ImageAnalyzer`、`AgentOrchestrator` 写单测，这些都是纯函数，很好测。

**Q9. 为什么用高德不用 Google Maps？**
> 国内可用性 + 定位精度。准备好这句就行。

**Q10. 这个 App 的商业价值 / 目标用户是谁？**
> PPT 里要有，现在完全没有用户分析。

---

## 10. 结语：三句话总结

1. **你做了一个很漂亮的摄影社区 App，但它现在还不是"智能"的。** UI 部分的完成度（8.5/10）说明你有很好的产品感觉和 Compose 功底，这部分不用再改了。

2. **把精力从"再加一个页面"切换到"把一个算法做深"。** 一个能跑出 PSNR 对比表的超分模型，价值超过十个新页面；一个有状态机、有工具、有可解释日志的 Agent，价值超过一个漂亮的对话框。

3. **优先级顺序，请严格按这个来：**
   - 先修 **图片上传**（不然整个项目是演示不出来的）
   - 再修 **schema 漂移**（不然换台电脑就起不来）
   - 然后做 **图像分析 + 自适应处理**（让"智能处理"变成真的）
   - 再做 **Agent 状态机 + 时间线**（让"智能 Agent"变成真的）
   - 最后才做 **架构重构 / 地图优化 / 测试**

> 距离答辩如果还有时间，方案 A；如果只剩 3 周，走方案 B。但无论哪个方案，**P0-1（上传）和 P0-4（schema）必须这周做完**——它们不解决，其他一切都是在沙子上盖楼。