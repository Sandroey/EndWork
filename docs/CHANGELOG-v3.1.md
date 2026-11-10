# v3.1 产品与 UI 补完

> 针对 v3 交付后的复盘：**产品闭环缺一个发帖入口、社交网络缺"看人"这条边、
> AI 助手是个不能输入的装饰面板、列表页没有空/错/载三态**。
> 这一轮全部补上，同时抽出设计令牌与公共组件，把散落的硬编码收口。

验收状态：

| 项 | 状态 |
|---|---|
| 后端 pytest | ✅ **40 passed**（新增 7 个他人主页用例）|
| v3.1 新接口在线验收 | ✅ **17/17 PASS**（含路由不冲突验证）|
| Kotlin 静态检查 | ✅ 51 个文件，括号配平 / 悬空引用 / 未使用导入全过 |
| Android 编译 | ⚠️ 仍未能验证（本机无 JDK/SDK） |

---

## 一、产品功能：补上闭环

### 1. 发布作品（新增 `CreatePostActivity`）🔴 最高优先级

**问题**：v3 之后，全 App **只有 Agent 自动流水线会调用 `createPost`**。
不开 AI、AI 失败、或断网，**用户根本无法发布任何作品——社区是只读的**。
首页没有发布按钮，"我的"页面也只有资料/设置/相册三个入口。

这与"图片社区"的产品定位是矛盾的：v3 之前用户发的 3 张图（db 里 post 7/8/12）
其实是拍照后 Agent 塞进去的，用户并没有自己"发"过一条。

**新增页面流程**：

```
选图（系统相册，GetContent）
  → 解码（inSampleSize 降采样到 2048，EXIF 方向烘进像素）
  → 读取 EXIF（光圈/快门/ISO/焦距，读不到就隐藏该区块）
  → 自动定位 + 逆地理编码填地名（拿不到就让用户手填，不阻塞）
  → 选风格（原图 + 8 种影调，实时本地预览，走 FilterProcessor.applyPreview）
  → 写文案（300 字上限 + 字数统计）
       └─ 「AI 帮我写」：先上传成品 → /api/ai/caption → 3 条候选，点一条替换
  → 发布：上传（复用已上传的 URL，风格变了才重传）→ /api/posts
```

**入口**（两处，覆盖不同使用路径）：
- 首页右下角悬浮「+」按钮
- 「我的」页面顶部「发布作品」渐变卡片

发布成功后回到首页并自动刷新列表（`ActivityResult` 回传 postId → `feedRefreshToken++`）。

**为什么把 AI 文案放在这里而不是只留给 Agent**：
大部分用户想要的是"发一张照片"，而不是"让 AI 全自动处理一遍"。
Agent 是给愿意被试的人用的；手动发布才是日活主力路径。

---

### 2. 他人主页（新增 `UserProfileActivity` + 后端接口）

**问题**：v3 里点作者头像**没有任何跳转**。你关注了一个人，
既看不到他/她的主页，也看不到他/她还拍过什么。
"关注"这个动作因此没有回报，社交网络是断的（只有内容维度，没有人维度）。

**后端新增**
| 接口 | 说明 |
|---|---|
| `GET /api/user/{id}/overview` | 公开资料 +（作品/获赞/关注/粉丝）+ `followed` + `isSelf`，**不返回 email/phone** |
| `GET /api/user/{id}/posts` | 他人作品列表（公开，支持分页） |

**前端页面**：`AppTopBar` + 头像/昵称/简介/城市 + 四格统计 + 关注按钮（乐观更新粉丝数）+ 3 列作品网格。
点作品进详情；自己看自己时隐藏关注按钮。

**入口**：作品详情页的作者头像/昵称（原来那里只显示 `@username`，现在显示"查看主页"）。

> 路由安全性：`/{user_id}/overview` 与 `/{user_id}/posts` 都是两段路径，
> 不会遮蔽一段的 `/posts`、`/stats`、`/following`。已用在线用例逐条验证。

---

### 3. AI 助手面板可用了（重写 `AiAssistantPanel`）

**问题**：v3 的首页悬浮 AI 面板里**没有 `TextField`**，
`input` / `keyboardController` 声明了从未使用 —— 点开只能看两句欢迎语，
发不出任何消息。首页那个 AI 按钮基本是个装饰。

**重写内容**
- 真正的消息流（用户/AI 气泡，自动滚到底部）
- 输入框 + 发送按钮 + 键盘 `Send` 动作
- 「思考中…」加载态
- 4 个快捷指令（构图 / 调色 / 超分 / 文案），解决"不知道能问什么"
- 未登录时给出明确指引而不是静默失败
- 下滑把手关闭（拖拽只绑在把手上，不抢列表滚动和输入框手势）
- `imePadding()` 保证键盘弹出时输入框不被遮挡

---

### 4. 列表三态 + 卡片直接点赞（Feed）

**问题**：`DiscoverFeed` / `FollowingFeed` 失败时只弹 Toast，然后渲染一块空屏 ——
用户分不清"没人发"和"网断了"，也没有重试入口。同时没有加载骨架，首屏是一块黑。

**改动**
- 抽出 `PostGridSection` 统一处理 **骨架屏 / 错误态（带重试）/ 空态（带行动按钮）/ 正常列表**
- 两份 Feed 合并到同一实现，删掉重复代码（DiscoverFeed + FollowingFeed 从 ~160 行降到 ~50 行）
- 卡片右下角可直接点赞（心形 + 计数），不用进详情页再点
- 点赞失败**不弹 Toast**（浏览时不打断），保持原状态

---

### 5. 「我的」页面补齐入口

| 入口 | 之前 | 现在 |
|---|---|---|
| 发布作品 | ❌ 不存在 | ✅ 渐变卡片 |
| 我的作品 | ❌ 页面存在但无入口 | ✅ → `MyPhotosActivity` |
| 我的收藏 | ❌ 页面存在但无入口 | ✅ → `MyFavoritesActivity` |
| 最近发布 | 显示全部（列表很长） | 只显示 3 条，完整列表走"我的作品" |

> `MyPhotosActivity` / `MyFavoritesActivity` / `PhotoDetailActivity`
> 三个页面在 v3 里是**已注册但从未被启动**的孤儿页面，现在接上了。

---

### 6. 设置页「清除缓存」从假按钮变成真功能

**问题**：`ActionRow("清除图片缓存", "当前缓存约 128 MB")` 后面是 `// TODO: 清除缓存` ——
数字是写死的，点击什么也不发生。

**现在**：进页面统计 `cacheDir` 真实占用并显示；点击清空（Coil 磁盘缓存 + Agent 中间产物），
完成后 Toast 报告释放了多少。

---

## 二、设计逻辑

### 7. 设计令牌（新增 `ui/theme/Design.kt`）

**问题**：同一个页面里散落着 `Color(0xFF050505)`、`Color.White.copy(alpha = 0.42f)`、
`16.dp`、`13.sp`；8 个文件各自定义一套 `Bg / Surface / Muted / Light`。
改一个颜色要改 8 处，浅色主题根本对不上，新页面抄老页面抄出一堆细微偏差。

**收敛为**
```kotlin
Space    // xxs 2 / xs 4 / s 8 / m 12 / l 16 / xl 20 / xxl 28 / huge 40
Radius   // xs 6 / s 10 / m 14 / l 18 / xl 24 / hero 28 / pill 100
Motion   // instant 90 / fast 160 / normal 220 / slow 320 / page 380
Alpha    // disabled .30 / muted .42 / secondary .62 / strong .88
FontSize // micro 9 / caption 10 / label 11 / body 13 / bodyLarge 15 / title 17 / headline 22
AppColor // background / surface / stroke / textPrimary / textSecondary / accent / danger ...
```

`AppColor` 全部从既有的 `LiquidBlack` 派生，**不另起一套色板**，
语义名也比 `Surface2` 更能表达意图。

### 8. 公共组件（新增 `ui/components/`）

| 组件 | 替代了什么 |
|---|---|
| `AppTopBar` + `TopBarIconButton` + `TopBarTextButton` | 4 个 Activity 各自手写的返回栏（间距/字号/图标尺寸全不一样）|
| `EmptyState` | 各处 `Text("暂无内容")` |
| `ErrorState` | "只弹 Toast 然后空屏" |
| `LoadingState` / `SkeletonBlock` / `FeedSkeleton` | 一个居中的 `CircularProgressIndicator` |
| `CompactButton` / `SectionTitle` | 散落各处的 `clickable Box` |

`AppTopBar` 的返回按钮固定 48dp 触控区 —— 顺带修掉原有页面
`Icon(size(24.dp)).clickable` 触控区过小的问题。

### 9. 相机 Tab 状态不再丢失

**问题**：`AppNavigation` 用 `when (selectedTab)` 切换，**切到首页再切回相机，
快门 / ISO / EV / 滤镜 / 倍率全部重置回 AUTO**，CameraX 也要重新 bind。

**修复**
- `AppNavigation` 用 `rememberSaveableStateHolder()` 包裹 Tab 内容
- `CameraScreen` 的 6 个用户可见参数由 `remember` 改为 `rememberSaveable`
  （`selectedStyle` / `selectedZoom` / `shutterValue` / `isoValue` / `evIndex` / `aiEnabled`）

> 注意：CameraX 的绑定对象本身无法保存，切回来仍会重新 bind（这是 API 限制），
> 但**用户设定的参数会保留**，这才是用户感知到的部分。

---

## 三、代码清理

| 文件 | 处理 | 原因 |
|---|---|---|
| `pages/PlaceholderPage.kt` | 删除 | 没有任何引用的假页面（"敬请期待"） |
| `pages/AppType.kt` | 删除 | `T` 字体常量，0 引用 |
| `LiquidGlassTest.kt` | 删除 | 测试函数留在 main source set |
| `ui/glass/GlassEffect.kt` | 删除 | `liquidGlass` modifier 0 引用，且用了 API 33+ 的 `RuntimeShader` 却无版本守卫 |
| `ui/theme/Color.kt` | 删除 | Compose 模板残留的 `Purple80` 等 |
| `navigation/ProfilePage` 枚举 / `onMenu` 参数 | 删除 | 指向假页面，已由真实页面取代 |
| `FeedScreen` DiscoverFeed/FollowingFeed | 合并 | 两份几乎相同的实现 |

---

## 四、改动文件清单

**新增（7）**
```
ui/theme/Design.kt                      设计令牌
ui/components/StateViews.kt             空/错/载/骨架/按钮/小节标题
ui/components/AppTopBar.kt              统一顶栏
screens/CreatePostActivity.kt           发布流程
screens/UserProfileActivity.kt          他人主页
tools/LocationHelper.kt                 定位与逆地理编码（协程版）
backend/tests/test_user_profile.py      7 个新接口用例
```

**修改（12）**
```
server/ApiService.kt            + getUserOverview / getUserPostsById / PublicUserOverview
navigation/AppNavigation.kt     + 发布入口 / SaveableStateHolder / 删除假页面状态
screens/FeedScreen.kt           + 三态 / 卡片点赞 / 发布 FAB / 合并两份 Feed / 公共组件
screens/ProfileScreen.kt        + 发布卡片 / 我的作品 / 我的收藏 / 移除 onMenu
screens/CameraScreen.kt         + rememberSaveable（6 个参数）
screens/FeedPostDetailActivity.kt  + 点作者进主页
pages/AiAssistantPanel.kt       重写为可用对话面板
SettingsActivity.kt             + 真实缓存统计与清理
MyPhotosActivity.kt             + 空态"去发布"
imaging/ImageIo.kt              + decodeSampledFromUri / applyExifFromUri / downscale
AndroidManifest.xml             + 两个新 Activity
backend/app/routers/users.py    + /{id}/overview /{id}/posts
backend/app/schemas.py          + PublicUserOverview
```

---

## 五、仍未做（下一轮建议）

按"答辩能不能讲"排序：

1. **Room + 离线缓存** —— Feed 每次进都打网络，地铁里就是空屏。加 Room 后可离线浏览、
   发布可排队重试（这是论文"离线优先"的最好素材）。
2. **草稿箱** —— 拍完/写完没发就退出，内容全丢。
3. **评论删除 / 回复** —— 现在只能发不能删，自己发错的评论也删不掉。
4. **搜索历史持久化** —— `FeedSearchScreen` 里 `history` 是 `rememberSaveable`，重启即丢。
5. **地图缩略图 Marker + 聚合** —— 现在统一青色标记，点密集时糊成一团。
6. **深色/浅色双主题真正生效** —— 令牌已经抽好，但所有页面仍按深色硬编码。
7. **无障碍** —— 仍有 ~20 处 `Icon(contentDescription = null)`，图片的 alt 也偏弱。
8. **MVP 重构（ViewModel + Repository）** —— 状态仍在 Composable 里，发布页的状态特别多。

---

## 六、构建验证（实机编译记录）

> 这一节是**真实编译**的结果，不是静态推演。
> 环境：Windows 10 / JDK 21.0.7 (Temurin) / Gradle 9.4.1 / AGP 9.2.1 / compileSdk 37

### 6.1 首次编译暴露的 4 个真问题（静态检查抓不到）

| # | 文件 | 症状 | 根因 | 修法 |
|---|---|---|---|---|
| 1 | `screens/CameraScreen.kt` | `Unresolved reference 'rememberSaveable'`（6 处）+ 连带 `compareTo` / `!` 报错 | `rememberSaveable` 在 `androidx.compose.runtime.saveable` 包，通配导入 `runtime.*` 盖不到 | 补 `import androidx.compose.runtime.saveable.rememberSaveable` |
| 2 | `screens/CameraScreen.kt` | `Unresolved reference 'worked'` / `isRecycled` / `Argument type mismatch: Any → Bitmap` | 位图变量声明在 `withContext {}` 内部，出了 lambda 作用域 | 提到 `pipelineScope.launch` 体内，lambda 里赋值、外面读取 |
| 3 | `agent/AgentModels.kt` | `Platform declaration clash: setSteps(List)` | `var steps by mutableStateOf(...)` 自动生成的 setter 与手写的 `fun setSteps()` JVM 签名冲突 | 改名为 `updateSteps()`，同步 3 处调用 |
| 4 | `screens/FeedScreen.kt` | `Argument type mismatch: Function0<Any> → Function0<Unit>?` | `{ attempt++ }` 的值是自增前的 Int，lambda 推断成 `() -> Int` | 改成 `{ attempt += 1 }`（赋值表达式返回 Unit） |

第 5 个（R8 阶段）：

| 5 | `app/proguard-rules.pro` | `minifyReleaseWithR8 FAILED：Missing class com.amap.ams.gnss.GnssSoftLocator / net.jafama.FastMath` | 高德 SDK 自身字节码引用了未随包发布的类 | 按 AGP 生成的 `missing_rules.txt` 补 `-dontwarn` |

### 6.2 构建环境的两个坑

**坑一：Android Studio 自动生成了 `.gradle/gradle-daemon-jvm.properties`，要求守护进程跑 JDK 25**

```properties
toolchainVersion=25   # ← 本机只有 JDK 21，Gradle 于是去 foojay / GitHub 下载 JDK 25，国内必超时
```

处理（已写入工程的 `gradle.properties`）：

```properties
org.gradle.java.installations.auto-download=false
org.gradle.java.installations.paths=C:/Users/<你>/.gradle/jdks/eclipse_adoptium-21-amd64-windows.2
```

并把 `gradle-daemon-jvm.properties` 的 `toolchainVersion` 改为 `21`。

> 注意：**Android Studio 每次 Sync 可能会把这个文件重新生成回 25**。
> 如果又报 JDK 25 下载失败，重复改一次，或者把工程放到有 JDK 25 的环境。

**坑二：工程路径含中文，AGP 直接拒绝构建**

```
Your project path contains non-ASCII characters. This will most likely cause the build to fail on Windows.
```

已加 `android.overridePathCheck=true` 放行，实测**能正常编译打包**。
但更稳妥的做法是把工程放在纯英文路径（如 `D:\AndroidProjects\docApp`）。

### 6.3 最终结果

```
:app:compileDebugKotlin    BUILD SUCCESSFUL
:app:assembleDebug         BUILD SUCCESSFUL   → app-debug.apk            138.9 MB
:app:assembleRelease       BUILD SUCCESSFUL   → app-release-unsigned.apk 118.7 MB
                                    （临时开启 R8 验证：72.8 MB，混淆规则有效）
backend pytest                               → 40 passed
```

> 138 MB 主要是高德 3D 地图 SDK 的多 ABI `.so`。
> 若要瘦身：在 `app/build.gradle.kts` 里加
> `ndk { abiFilters += listOf("arm64-v8a", "armeabi-v7a") }`，可去掉 x86 分支。

### 6.4 当前 release 仍是 `isMinifyEnabled = false`

混淆规则已经修到 R8 能通过，但**只在编译期验证过，没有真机运行验证**。
Moshi 反射 + 高德 SDK 在混淆后是否运行期正常，需要装机实测。
答辩前如果没有余力做真机回归，建议保持关闭；要开就一定要在目标机上完整走一遍主流程。

### 6.5 剩余警告（不影响运行）

14 处 Material 图标 deprecation 提示，例如：

```
'Icons.Filled.ArrowBack' is deprecated. Use the AutoMirrored version at Icons.AutoMirrored.Filled.ArrowBack.
```

涉及 `GalleryActivity` / `SettingsActivity` / `UserInfoActivity` / `AiAssistantPanel` /
`FeedPostDetailActivity` / `FeedScreen` / `ProfileScreen` / `AppTopBar`。
AutoMirrored 版本会在 RTL 语言下自动镜像，属于体验优化，可留到最后统一处理。

---

## 七、v3.2 交互与布局修整（实机验证）

> 环境：OnePlus PHB110 / Android 16 / 1220×2712 / 480dpi

### 7.1 加载失败不再弹报错（`PostGridSection`）

后端没起或隧道断了，是开发期最常遇到的状态。原来会显示一个红色错误卡片 + 重试按钮，
既难看也没用（用户能做的只有等）。现在：

```
加载失败 → 只显示转圈 +「正在加载…」+ 三个呼吸点 → 2.5 秒后静默重试 → 服务回来列表自己出现
```

关键点：用 `loadedOnce` 区分「从没成功过」和「数据为空」——
只有成功拉取过才允许显示空态，否则一直转圈，绝不出现报错文案。
实测：关掉后端冷启动 App → 转圈；再启动后端 → **无需重启 App，列表自动出现**。

新增组件 `ConnectingState`（`ui/components/StateViews.kt`）。

### 7.2 AI 面板的动画与布局重做

| 项 | 改前 | 改后 |
|---|---|---|
| 出现动画 | 整块从顶部滑下 | 遮罩淡入 + 面板 spring 下滑（dampingRatio 0.82） + 缩放 0.94→1 |
| 消息区高度 | 写死 `300.dp` | `weight(1f)`，键盘弹出自动收缩 |
| 面板高度 | 内容撑开 | `fillMaxHeight(0.94f)` + `statusBarsPadding` + `imePadding` |
| 输入框 | M3 `TextField` 强行压到 46dp，**文字被竖向裁掉一半** | `BasicTextField` + 自绘装饰盒，48dp 内完整显示 |
| 快捷指令 | 横向滚动，第 4 个被硬切在屏幕边缘 | `FlowRow`，最多 3 个一行自动换行 |
| 导航栏 | 盖在遮罩上面，很突兀 | 面板打开时淡出（alpha 0）并吞掉点击 |
| 发布按钮 | 浮在遮罩上 | 面板打开时一起淡出 |
| 清空对话 | 无入口 | 消息 > 2 条时出现刷新按钮 |

顺手修掉一个真实缺陷：面板整体那个「吞点击」的 `clickable` 换成被动 `pointerInput`，
语义更准确（只参与命中测试，不消费事件）。

实测：点快捷指令 → 用户气泡 + AI 回复正常出现；点关闭 → 导航栏与发布按钮恢复。

### 7.3 首行卡片被顶栏遮挡

`CompactFeedTopBar` 是**悬浮**在内容之上的（高 76dp），而列表的 `contentPadding.top`
只有 `Space.xs`（4dp），于是第一张卡的上半截藏在玻璃条背后。

改为：`contentTopPadding = 76.dp + Space.m`（88dp），由 `FeedScreen` 计算后传给
`DiscoverFeed` / `FollowingFeed`。实测首行卡片完整显示在顶栏下方。

### 7.4 最后一张卡被底栏压住

底栏高度是 Scaffold 的 `bottomBar`，但 `FeedScreen` 只用了
`innerPadding.calculateTopPadding()`，完全忽略了 `bottom`。

改为：`contentBottomPadding = innerPadding.calculateBottomPadding() + 76.dp`
（导航栏 + 52dp 发布按钮 + 余量）。发布按钮也同步改为 `bottom = bottomInset + Space.l`，
不再压在导航栏上。实测滚到列表底部，最后一张卡与导航栏之间有明确空隙。

### 7.5 已知遗留（不影响本次需求）

导航栏无障碍树里每个 Tab 会出现两次（`Icon` 的 `contentDescription` + `Text`），
属于正常语义重复；但截图里玻璃胶囊下边缘能看到一截被裁切的文字，尚未定位。
另外状态栏图标在深色背景上对比度偏低（`windowLightStatusBar` 未设置）。