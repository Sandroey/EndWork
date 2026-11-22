# 迁移清单 · 2026-11-20

从 `D:\OSwork` 迁到 `D:\EndWork`。同一磁盘内为原地 rename，文件时间戳与权限保持不变；迁移后已从新路径重新编译与测试。

## 1 主工程

| 原路径 | 新路径 | 说明 |
|---|---|---|
| `D:\OSwork\graduation-project\project` | `D:\EndWork\project` | 当前版本源码：backend / database / MPfor200 / tools |
| `D:\OSwork\graduation-project\docs` | `D:\EndWork\docs` | 架构、变更、评审、任务书、截图、品牌资产 |
| `D:\OSwork\graduation-project\snapshots` | `D:\EndWork\snapshots` | 28 个液态玻璃历史版本（含 app-debug.apk 与 restore.ps1） |
| `D:\OSwork\graduation-project\.git` | `D:\EndWork\.git` | 仓库根上提一层，跟踪路径 `docs/`、`project/` 不变，历史完整 |
| `.editorconfig` / `.gitattributes` / `.gitignore` | `D:\EndWork\` | 仓库配置 |
| `D:\OSwork\graduation-project\dist\MPfor200-1.2.1` | `D:\EndWork\releases\quickstart-1.2.1` | 1.2.1 快速部署包（APK + 后端 + 数据 + 脚本） |

`snapshots\*\restore.ps1` 里用 `..\..\project\MPfor200` 定位工程，`snapshots/` 与 `project/` 仍是同级目录，脚本无需改动即可用。

## 2 交付物

| 原路径 | 新路径 |
|---|---|
| `D:\OSwork\MPfor200-1.2.1.apk` | `D:\EndWork\releases\MPfor200-1.2.1.apk` |
| `D:\OSwork\MPfor200-1.2.1-quickstart.zip` | `D:\EndWork\releases\MPfor200-1.2.1-quickstart.zip` |
| `D:\OSwork\MPfor200-1.2.1-quickstart.zip.sha256` | `D:\EndWork\releases\MPfor200-1.2.1-quickstart.zip.sha256` |
| `D:\OSwork\backup\mpfor200-installed-20261119.apk` | `D:\EndWork\releases\mpfor200-installed-20261119.apk` |

## 3 散落资源

| 原路径 | 新路径 |
|---|---|
| `D:\OSwork\*.png`（22 张，now / fix-* / frost-* / nav-now / shot-* / v-* / v2-*） | `D:\EndWork\docs\screenshots\lab\` |
| `D:\OSwork\crop_tool.py` | `D:\EndWork\tools\crop_tool.py`（路径已改为 `docs\screenshots\lab`） |
| `D:\OSwork\frp-watchdog.ps1` / `.log` | `D:\EndWork\tools\frp-watchdog.ps1` / `.log`（脚本内路径已改） |
| `D:\OSwork\AndroidLiquidGlassView-1.0.5` | `D:\EndWork\references\AndroidLiquidGlassView-1.0.5`（液态玻璃参考实现） |
| `D:\OSwork\_uv.log` / `_uv.err` | `D:\EndWork\project\backend\logs\uvicorn-20261119.out.log` / `.err.log`（其实是后端日志，不是包管理器日志） |
| `D:\OSwork\README.md` | `D:\EndWork\docs\archive\OSwork-工作区索引-迁移前.md` |
| `D:\OSwork\_organize-manifest-20261110.txt` | `D:\EndWork\docs\archive\_organize-manifest-20261110.txt` |

## 4 未迁移（与毕设无关，留在原处）

| 路径 | 内容 |
|---|---|
| `D:\OSwork\aliyun-plugin` | 阿里云代金券 Cordis 插件 |
| `D:\OSwork\kernelsu-modules` | KernelSU / Magisk 模块（sidekey、perf-qcom、adblock-hosts、thanox-clear） |
| `D:\OSwork\cds_pkg.txt` | 侧键模块抓包日志 |
| `D:\OSwork\sidekey_capture.log` | 侧键模块抓包原始日志（26 MB） |

## 5 文本内路径改写

以下文件里的 `D:\OSwork\...` 已改成本地新路径（不改变语义）：

- `project\MPfor200\gradle.properties`（工程路径注释）
- `project\backend\app\__init__.py`、`app\routers\__init__.py`
- `docs\毕设工程化整改方案.md`、`docs\液态玻璃-实现说明.md`
- `snapshots\liquid-glass-*\README.md`（12 个）
- `releases\quickstart-1.2.1\**` 内同名文档
- `tools\crop_tool.py`、`tools\frp-watchdog.ps1`