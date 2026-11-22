# D:\EndWork · 毕业设计工作区

**留白 MPfor200** —— 基于数字图像智能处理与智能 Agent 的移动端摄影社区
Android（Kotlin / Jetpack Compose）· FastAPI · MySQL

本工作区由 `D:\OSwork` 迁移而来（2026-11-20），只放毕业设计相关的东西；迁移明细见
[迁移清单](docs/MIGRATION-20261120.md)。

---

## 1 目录索引

```
D:\EndWork\
├── project\                    ★ 当前版本源码（可编译、可跑测试）
│   ├── backend\                  FastAPI 后端（32 个 py 文件 / 6 个测试文件）
│   ├── database\                 schema.sql · seed.sql · migrate_v3.py · migrate_review.py
│   ├── MPfor200\                 Android 工程（106 个 .kt，app + core 两个模块）
│   ├── tools\gradle-fix.ps1      Gradle 发行包缓存地址修复
│   ├── pyproject.toml            pytest / ruff 配置
│   └── README.md                 项目主文档（功能、技术栈、快速开始）
│
├── docs\                       文档与素材
│   ├── ARCHITECTURE.md            架构与算法
│   ├── CHANGELOG-v3.md            v2 → v3
│   ├── CHANGELOG-v3.1.md          v3 → v3.2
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

## 5 历史版本回溯

```powershell
cd D:\EndWork\snapshots\liquid-glass-2.0-local
powershell -ExecutionPolicy Bypass -File .\restore.ps1
```

`restore.ps1` 用 `..\..\project\MPfor200` 定位工程并覆盖 `app\src\main`，安装对应
`app-debug.apk`。目录层级保持原样，脚本可直接运行。

---

## 6 打包产物

`package\` 下有两个文件：源码包（229 个文件，含 README / 后端 / Android / 数据库 / 文档）
与本次编译的 APK，校验值见 [package/README.md](package/README.md)。

---

## 7 验证记录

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

> 后端现在仍在 8000 端口运行（从新路径启动）；日志在 `project\backend\uvicorn.*.log`。

---

## 8 留在 `D:\OSwork` 的东西

与毕设无关，未迁移：`aliyun-plugin\`（阿里云代金券插件）、`kernelsu-modules\`
（KernelSU 模块）、`cds_pkg.txt`、`sidekey_capture.log`。后端旧的运行日志
（原名 `_uv.log` / `_uv.err`）已归到 `project\backend\logs\`。