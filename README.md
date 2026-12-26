# D:\EndWork · 毕业设计工作区

**留白 MPfor200** —— 基于数字图像智能处理与智能 Agent 的移动端摄影社区
Android（Kotlin / Jetpack Compose）· FastAPI · MySQL

> **稳定完整基准 v4.4.1（Android `2.4.1` / `versionCode 16`）** — 保留 C01，补齐 Save Only、登录欢迎页和 UI polish；本地离线验收通过，实际发布状态见 GitHub Releases。详见 [CHANGELOG-v4.4.1](docs/CHANGELOG-v4.4.1.md)。
> 已发布历史版本 `v4.4`（2.4.0 / code15）记录后端 236、Android JVM 207，合计 443；这些是历史结果，并非 v4.4.1 本次重新实跑。
> v4.4.1 本轮：Android 全量 JVM **241/241**（38 类，0 失败/跳过/错误；core 无测试源），assembleDebug 与 AndroidTest 编译打包通过（仪器测试未运行）；后端源未变，独立纯节点 **8/8**（其余 228 未重跑）。无新真机、真实认证/付费模型验证。
> GitHub Releases：[v4.4](https://github.com/Sandroey/EndWork/releases/tag/v4.4) · [全部版本](https://github.com/Sandroey/EndWork/releases)

本工作区由 `D:\OSwork` 迁移而来（2026-11-20），只放毕业设计相关的东西；迁移明细见
[迁移清单](docs/MIGRATION-20261120.md)。

---

## 1 目录索引

```
D:\EndWork\
├── project\                    ★ 当前版本源码（可编译、可跑测试）
│   ├── backend\                  FastAPI 后端（含多智能体协同、异步超分队列、E1–E6 评测脚本与 Dockerfile）
│   ├── database\                 schema.sql · seed.sql · migrate_v3.py · migrate_review.py
│   ├── MPfor200\                 Android 工程（app + core 两个模块，含液态玻璃、触感、人像骨骼与场景配准）
│   ├── docker-compose.yml        MySQL 8 + FastAPI 一键容器化部署编排
│   ├── tools\gradle-fix.ps1      Gradle 发行包缓存地址修复
│   ├── pyproject.toml            pytest / ruff 配置
│   └── README.md                 项目主文档（功能、技术栈、快速开始）
│
├── docs\                       文档与素材
│   ├── ARCHITECTURE.md            架构与算法
│   ├── CHANGELOG-v3.md            v2 → v3
│   ├── CHANGELOG-v3.1.md          v3 → v3.2
│   ├── CHANGELOG-v3.3.md          v3.3 高像素拍摄（32/50/200 MP）
│   ├── CHANGELOG-v3.4.md          v3.4 专业修图与编辑
│   ├── CHANGELOG-v3.5.md          v3.5 社区互动落库与定位链路
│   ├── CHANGELOG-v3.7.md          v3.7 城市优先搜索、串文详情页与滤镜/安全加固
│   ├── CHANGELOG-v3.8.md          v3.8 全套 Liquid Glass UI 交互与深浅色主题
│   ├── CHANGELOG-v3.9.md          v3.9 AI 创作闭环、人像骨骼与场景配准、三 Agent 审计、异步超分与导向滤波
│   ├── CHANGELOG-v4.0.md          v4.0 相机重构、120× 超长焦雷达与 7 大计算摄影管线（XPAN/HQ/夜景/实况/RAW/AGSL）
│   ├── CHANGELOG-v4.1.md          v4.1 三层自适应 12.6MP Ultra HDR、端云协同 16-bit RAW 夜景与 CameraX 1.5.3 升级
│   ├── CHANGELOG-v4.2.md          v4.2 统一底部滑动模式条、长按高速连拍、夜景 3s/10s 端云 v2、实况 1080P 流与两亿超清即梦精修
│   ├── CHANGELOG-v4.2.1.md        v4.2.1（小版本）实时滤镜与云端调色链路、本地夜景精修、人像模拟景深/光圈控制与 AI 动效
│   ├── CHANGELOG-v4.3.md          v4.3 沉浸 AI 拍摄与步骤级回滚重跑、哈苏风 2D 调色盘滤镜工作台、即梦夜景精修去噪与渲染/层级修复
│   ├── CHANGELOG-v4.4.md          v4.4 Dot 流式摄影助手与离线语音、取景视觉识别/文档扫描、Agent 步骤质量门禁
│   ├── PHOTOGRAPHY-AGENT-PLAN.md  摄影 Agent 闭环与优化联合开发计划
│   ├── baseline-android.md        Android 取景入口基线与降幅重试验证（C00/C01）
│   ├── 工作报告\                  产品 / 前端 / 后端 / Agent / 测试 / 架构 / 集成交付工作报告
│   ├── 任务书-功能对照与实现状态.md
│   ├── 09250815何博文 任务书.docx   课题任务书原件
│   ├── *评审与改进方案 / *工程化整改方案 / 各专题实现说明
│   ├── images\                    开发期截图（camera / post-detail / run-verify / studio / ui-glass）
│   ├── screenshots\lab\           液态玻璃迭代实验截图（23 张，含真机验证截图）
│   ├── brand\                     图标、Logo 与渲染脚本
│   ├── archive\                   迁移前的旧工作区索引与整理清单
│   └── MIGRATION-20261120.md      本次迁移清单
│
├── releases\                   交付物
│   ├── MPfor200-1.2.1.apk                  1.2.1 安装包（146 MB）
│   ├── MPfor200-1.2.1-quickstart.zip       快速部署包 + .sha256
│   ├── mpfor200-installed-20261119.apk     真机已验证的安装包（149 MB）
│   └── quickstart-1.2.1\                   快速部署包解压版（android/apk/backend/database/scripts）
│
├── snapshots\                  28 个液态玻璃历史版本，每个含 src-main + app-debug.apk + restore.ps1
├── references\AndroidLiquidGlassView-1.0.5\   液态玻璃参考实现（第三方）
├── tools\                       crop_tool.py（截图裁切）· frp-watchdog.ps1（隧道看门狗）
├── package\                     打包产物（zip / apk / SHA256SUMS）
└── .git\                       仓库（根目录上提，历史完整；跟踪 docs/ 与 project/）
```

---

## 2 环境要求

| 组件 | 版本 | 本机实测 |
|---|---|---|
| Python | 3.10+ | 3.14.6（`D:\anaconda\python.exe`） |
| MySQL | 8.0+ | MySQL80 服务，`127.0.0.1:3306` 正常 |
| JDK | 17+ | 21（`C:\Users\H\.gradle\jdks\eclipse_adoptium-21-amd64-windows.2`） |
| Android SDK | compileSdk 37 | `C:\Users\H\AppData\Local\Android\Sdk`（platform 37.0 + build-tools 36.0.0） |
| Gradle | 9.4.1 | wrapper 已配腾讯云镜像，本机已缓存 |
| numpy | ≥1.26 | 2.5.5（多帧融合） |
| OpenCV | 4.11 | `opencv-contrib-python-headless==4.11.0.86`（**必须锁 4.x**，5.x 已移除 TF 导入器） |

---

## 3 后端：装依赖 → 建库 → 启动

依赖已经装进 `project\backend\.venv`（可直接用）。要重新装：

```powershell
cd D:\EndWork\project\backend
python -m venv .venv
.\.venv\Scripts\python.exe -m pip install -r requirements-dev.txt -i https://mirrors.aliyun.com/pypi/simple/
```

`requirements-dev.txt` 会把运行时依赖（fastapi / uvicorn / sqlalchemy / pymysql /
cryptography / PyJWT / bcrypt / Pillow / python-multipart / requests）连同 pytest、httpx 一起装上。

**配置**：`backend\.env` 已存在（DB 口令、JWT、DeepSeek 与方舟的 Key 都在里面，不要外发）。
换机器或改网络时至少要改这行：

```ini
PUBLIC_BASE_URL=http://<电脑的局域网 IP 或 adb reverse 后的 127.0.0.1>:8000
```

**建库**（本机已有 `mpfor200` 库，需要重建才执行）：

```powershell
mysql -u root -p < D:\EndWork\project\database\schema.sql
mysql -u root -p < D:\EndWork\project\database\seed.sql
```

**启动**：

```powershell
cd D:\EndWork\project\backend
.\.venv\Scripts\python.exe -m uvicorn app.main:app --host 0.0.0.0 --port 8000
```

- <http://127.0.0.1:8000/docs> 交互式 API 文档
- <http://127.0.0.1:8000/healthz> 数据库连通性
- 测试：`cd D:\EndWork\project && .\backend\.venv\Scripts\python.exe -m pytest -q`
  （自动建 `mpfor200_pytest` 测试库，不碰正式库；LLM 未配置时全走本地规则）

---

## 4 Android：编译与安装

```powershell
$env:JAVA_HOME = 'C:\Users\H\.gradle\jdks\eclipse_adoptium-21-amd64-windows.2'
$env:ANDROID_HOME = "$env:LOCALAPPDATA\Android\Sdk"
cd D:\EndWork\project\MPfor200
.\gradlew.bat :app:assembleDebug --offline
# 产物：app\build\outputs\apk\debug\app-debug.apk
```

后端地址由 `gradle.properties` 的 `apiBaseUrl` 注入（当前为 `https://frp-six.com:60445/`）。
真机用 USB 隧道时改成 `http://127.0.0.1:8000/` 并执行：

```powershell
adb reverse tcp:8000 tcp:8000
adb install -r D:\EndWork\project\MPfor200\app\build\outputs\apk\debug\app-debug.apk
```

> 工程路径必须是纯英文（AGP 限制）——`D:\EndWork` 满足，原来的
> `android.overridePathCheck` 已不需要。

---

## 5 高像素拍摄（32 / 50 / 200 MP）

机型（motorola edge 70）的传感器确实是 5000 万（`activeArraySizeMaximumResolution`
= 8208×6160），但 HAL 对非白名单包删掉了高分辨率流配置与
`ULTRA_HIGH_RESOLUTION_SENSOR` 能力位，第三方应用最大只能拿到 **4096×3072（12.6 MP）**。

门锁在 `ro.camera.cfa.packagelist` 白名单与 `CONTROL_CAMERA`（`signature|privileged`）
权限上；改包名能解锁超广角副摄，但解不开 CFA 通道。

因此做成三档可选，互斥切换：

| 档位 | 链路 | 耗时 | 细节来源 |
|---|---|---|---|
| **32MP** | 端侧 Lanczos3 + 降噪 + USM | 瞬间 | 插值，无新信息 |
| **50MP** | 连拍 6 帧 → 服务端配准 → 鲁棒融合 → ESPCN×2 | 约 90 s | 网络先验 |
| **200MP** | 同上 → Lanczos×2 → ESPCN×2 | 约 93 s | 网络先验（只放大一次） |

**这三档提升的都是感知清晰度，不是真实光学分辨率。** 客观评测见
[CHANGELOG-v3.3](docs/CHANGELOG-v3.3.md)：正常光线下多帧融合甚至略输单帧
（−0.53 dB），增益只在暗光出现（+1.32 dB），因为四合一合并已经把高频低通掉了。

算法与服务端细节、踩坑记录、接口定义都写在
[docs/CHANGELOG-v3.3.md](docs/CHANGELOG-v3.3.md)。

---

## 6 历史版本回溯

```powershell
cd D:\EndWork\snapshots\liquid-glass-2.0-local
powershell -ExecutionPolicy Bypass -File .\restore.ps1
```

`restore.ps1` 用 `..\..\project\MPfor200` 定位工程并覆盖 `app\src\main`，安装对应
`app-debug.apk`。目录层级保持原样，脚本可直接运行。

---

## 7 打包产物

`package\` 下有两个文件：源码包（229 个文件，含 README / 后端 / Android / 数据库 / 文档）
与本次编译的 APK，校验值见 [package/README.md](package/README.md)。

---

## 8 验证记录

| 项 | 结果 | 时间 |
|---|---|---|
| 后端依赖安装（venv + 阿里云镜像） | 41 个包，Python 3.14.6 | 2026-11-20 20:02 |
| `pytest`（后端全量） | **66 passed**（43 warnings，3.6s） | 2026-11-20 20:05 |
| `:app:assembleDebug --offline` | BUILD SUCCESSFUL（1m18s，APK 147,047,929 字节） | 2026-11-20 19:59 |
| 从 `D:\EndWork\project\backend` 启动后端 | `/healthz` → `{"status":"ok","database":"up"}`，OpenAPI 33 条路由 | 2026-11-20 20:03 |
| APK 真机安装 | `adb install -r` → Success（motorola edge 70，Android 16） | 2026-11-20 20:08 |
| App 真机启动 | `MainActivity` 进程存活，Feed 拉到真实数据（图片 / 点赞 / 评论），截图见 `docs\screenshots\lab\run-check-20261120.png` | 2026-11-20 20:14 |
| 源码包解压后独立跑测试 | 66 passed（解压到临时目录用同一 venv 验证） | 2026-11-20 20:12 |
| git 仓库在新根可用 | `git status` 正常，历史完整（跟踪 `docs/`、`project/`） | 2026-11-20 20:15 |
| `pytest`（v3.3 改动后全量） | **114 passed**（43 warnings，4.6s） | 2026-12-01 22:30 |
| 50MP 真机全链路 | 连拍 6 帧 → 融合 38.3s → ESPCN 6.5s → **6144×8192 = 50.33 MP** | 2026-12-01 21:27 |
| 200MP 真机全链路 | 融合 38.3s → ESPCN 25.2s → **12288×16384 = 201.33 MP** | 2026-12-01 22:09 |
| 超分接口 `POST /api/ai/superres` | HTTP 200，target_mp=50 返回 50.33MP；=200 返回 201.33MP | 2026-12-01 21:03 |
| 多帧 SR 客观评测 | 暗光 +1.32 dB；正常光 −0.53 dB；含运动 −2.4 dB | 2026-12-01 14:30 |
| 图片编辑器真机验收 | 15 项调色 / HSL 三色带 / 滤镜强度 均可拖动生效 | 2026-12-02 21:10 |
| 裁剪导出 | 1:1 → 1920×1920；旋转/翻转/还原正常 | 2026-12-02 17:35 |
| 实时预览 | 2 秒拖动渲染 38 次（改动前 1 次），单次 27~40ms | 2026-12-02 21:15 |
| 社区互动落库 | 点赞/收藏/评论 15/15，每步重新查库比对 | 2026-12-04 11:10 |
| 分页加载 | 12/12/4 三页共 28 条，无重复，第 4 页空 | 2026-12-04 11:20 |
| 发帖写入坐标 | 库中 32.481723, 119.938203，与设备 GPS 一致 | 2026-12-04 11:50 |
| 地图定位到区 | 进「本地」停在海陵区（zoom 13），点地址可跳转并选中 | 2026-12-04 12:04 |
| `pytest`（v3.7 改动后全量） | **144 passed**（含搜索/城市归属/收藏数） | 2026-12-10 16:12 |
| 城市优先地区搜索 | 搜「泰州」「南京」「江苏」「北京」顶部优先对应城市，下方展示包含字段的地名 | 2026-12-10 15:28 |
| 串文风格帖子详情真机验收 | 多图并排露边、收藏数同步、图标防抖、评论长按菜单、到底上滑震动返回首页 | 2026-12-10 19:14 |
| Liquid Glass 全套组件 & 深浅色主题（v3.8） | 渐进柔光顶栏、Metaball 水滴菜单、折射开关/滑块/滑动确认、滚轮数字真机验收通过 | 2026-12-13 15:20 |
| 动态柔光背景 & 全站触感引擎 | AI 页掉帧率 0.36%、Feed 快速滚动 GPU p99=9ms；`dumpsys vibrator_manager` 验证毫秒级波形播放 | 2026-12-13 22:40 |
| v3.9 全栈闭环 & 异步超分 & 导向滤波 | AI 页长按对比/保存/精修/发布、智能配色与方案持久化、多风格文案+展签、异步超分队列、自导向滤波+EXIF 完整回写 | 2026-12-14 18:50 |
| E1–E6 自动化实验套件（`run_eval_suite.py`） | 画风护栏通过/拦截率 100%（4.53ms）、多帧融合 PSNR +7.86 dB、核心接口最高 p95 17.33 ms | 2026-12-14 18:47 |
| 人像骨骼检测 & 背景场景配准 & 双端单测全量 | 后端 `pytest` **181 passed** · Android JVM 单测 **127 passed**（共 **308 passed, 0 failed**） | 2026-12-15 19:38 |
| v4.0 相机重构 & 7 大计算摄影管线 | 120× 超长焦雷达、XPAN 65:24、FAST/HQ/夜景 ART/LiveArt/RAW 管线与暗房负片 AGSL 动效真机验收通过 | 2026-12-16 18:30 |
| v4.1 Ultra HDR & 端云 16-bit RAW 夜景 | CameraX 1.5.3 升级、三层自适应 12.6MP Ultra HDR、端云协同 16-bit RAW 夜景真机实测通过 | 2026-12-17 20:00 |
| v4.2 统一模式条 & 长按连拍 & 两亿超清精修 | 长按 30 连拍 ~13 张/秒（2.41s）、实况 1080P 硬件视频流、夜景 3s/10s 端云 v2 质检通过、后端 pytest 190 passed | 2026-12-18 22:00 |
| v4.2.1 人像景深 & 实时滤镜 & AI 动效 | ML Kit 人像分割模拟 `35/50/85mm` 焦段与 `f/1.4~f/8.0` 光圈、实时滤镜与云端融合、AGSL AI 动效真机验收 | 2026-12-20 18:08 |
| **v4.3 沉浸 AI 闭环 & 2D 调色盘 & 夜景精修** | 后端 `pytest` **194 passed** · Android JVM 单测 **181 passed**（共 **375 passed, 0 failed**）；真机录屏逐帧验收 AI 顶层动效、5 联调色盘零裁切切换与 Seedream 5.5 夜景去噪精修 | 2026-12-22 10:43 |
| **v4.4 Dot 助手 & 离线语音 & 取景识别 & Agent 质量门禁** | 后端 `pytest` **236 passed** · Android JVM 单测 **207 passed**（共 **443 passed, 0 failed**）；`assembleDebug` 通过；真机基线与降幅重试见 [baseline-android.md](docs/baseline-android.md)，详见 [CHANGELOG-v4.4.md](docs/CHANGELOG-v4.4.md) | 2026-12-26 19:32 |
| **v4.4.1 稳定完整基准** | Save Only、登录欢迎页及 UI polish；Android JVM **241/241**，APK 与 AndroidTest 仅编译成功；后端纯节点 **8/8**，其余 228 未重跑。详见 [CHANGELOG-v4.4.1.md](docs/CHANGELOG-v4.4.1.md)。 | 2026-12-26（构建验收） |

> 后端现在仍在 8000 端口运行（从新路径启动）；日志在 `project\backend\uvicorn.*.log`。

---

## 9 留在 `D:\OSwork` 的东西

与毕设无关，未迁移：`aliyun-plugin\`（阿里云代金券插件）、`kernelsu-modules\`
（KernelSU 模块）、`cds_pkg.txt`、`sidekey_capture.log`。后端旧的运行日志
（原名 `_uv.log` / `_uv.err`）已归到 `project\backend\logs\`。
