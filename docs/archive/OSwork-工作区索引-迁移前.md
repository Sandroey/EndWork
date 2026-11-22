# D:\OSwork 工作区索引

2026-11-10 整理。全部内容按用途分成三个顶层目录，命名统一为英文小写短横线。

```
D:\OSwork\
├── aliyun-plugin\          阿里云代金券插件（Cordis 插件）
├── kernelsu-modules\       KernelSU / Magisk 模块
├── graduation-project\     毕业设计「留白 MPfor200」
└── _organize-manifest-20261110.txt   本次整理的逐条迁移记录（可据此还原）
```

---

## 1. aliyun-plugin/

阿里云代金券查询插件，Cordis 插件格式（`cordis.patch.yml` + `index.js` + `client.js`）。

```
aliyun-plugin\
├── src\                    开发副本（是一个 git 仓库，有 .git）
│   ├── index.js            服务端逻辑（插件入口）
│   ├── client.js           客户端 UI
│   ├── cordis.patch.yml    Cordis 组合补丁
│   ├── icon.svg / locale\  图标与中英文案
│   └── package.json
├── releases\               打好的安装包
│   ├── aliyun-coupon-plugin-1.1.0.zip
│   └── aliyun-coupon-plugin-1.1.0-new.zip
└── original\
    └── aliyun-coupon-plugin.rar   最初收到的压缩包（原样留存）
```

> 注意：`src` 原来叫 `aliyun-coupon-plugin`，改名不影响 git 仓库本身。

---

## 2. kernelsu-modules/

四个模块，外加每个模块的历史版本包。每个模块目录都是**可以直接打包成 zip** 的结构
（`module.prop` + `customize.sh` + `service.sh` + …）。

```
kernelsu-modules\
├── adblock-hosts\          广告拦截 + 跳过App自动启用         v4.0 (versionCode 6)
├── perf-qcom\              骁龙性能调度 CPU/GPU               v4.0 (versionCode 6)
├── thanox-clear\           侧键清后台（Thanox）              v1.0 (versionCode 1)
├── sidekey\
│   ├── v5.1-current\       侧边按键 -> 铃声/免打扰/清后台      v5.1 (versionCode 29) ← 当前开发版
│   └── v4.9-legacy\        同一模块的旧开发副本                v4.9 (versionCode 27)
└── releases\               所有历史发布包，按模块分目录
    ├── adblock-hosts\      v3.1 / v4.0
    ├── perf-qcom\          v3.0 / v4.0
    ├── thanox-clear\       v1.0
    └── sidekey\            v4.2 / v4.3 / v4.4 / v4.6 / v4.7 / v4.8 / v4.9 / v5.0 / v5.1
```

> `sidekey` 是唯一在持续迭代的模块：工作目录用 `v5.1-current`，旧的留作 `v4.9-legacy`。
> 其余三个模块只有一个工作目录，直接对应各自的最新版本。

---

## 3. graduation-project/

毕业设计：**基于数字图像智能处理和智能Agent的移动端应用设计与实现**（App 名「留白」，包名 `com.example.mpfor200`）。

```
graduation-project\
├── mpfor200-final\         ★ 当前主工程（含编译产物，830 MB）
│   ├── MPfor200\           Android 工程（Kotlin + Compose，51 个源文件 / 约 1.36 万行）
│   ├── backend\            FastAPI 后端（32 个接口，pytest 40 个用例）
│   ├── database\           MySQL 建表脚本 + 幂等迁移脚本
│   ├── docs\               架构说明 + 两轮改造的 CHANGELOG
│   ├── tools\              gradle 镜像修复脚本
│   └── README.md           项目说明与快速开始
├── mpfor200-baseline\      早期基线快照（v3 时期的源码 + 开发工具）
│   ├── src\200MP\          当时的 Android/后端/数据库全量源码
│   └── _dev\               我写的一批校验脚本与依赖
│       ├── vendor\         pymysql（后端跑测试要用的 PYTHONPATH）
│       ├── kotlin_lint.py  括号 / 悬空引用 / 未使用导入检查
│       ├── kotlin_resolve.py    跨包符号解析检查
│       └── lambda_scope_check.py  lambda 作用域检查
├── archives\               历史交付物（只读，不再修改）
│   ├── 200MP_v3_clean\  200MP_v31_clean\  _pkg_v32\  _pkg_v33\
│   └── 200MP_v3_交付包.zip  200MP_v31_交付包.zip  200MP_最终交付包.zip
└── docs\
    └── MPfor200-项目评审与改进方案.md   第一轮评审报告
```

### 怎么用

**跑后端**

```powershell
cd D:\EndWork\mpfor200-final\backend
$env:PYTHONPATH='D:\EndWork\mpfor200-baseline\_dev\vendor'
python -m pytest tests -q                       # 40 passed
python -m uvicorn app.main:app --host 0.0.0.0 --port 8000
```

**编译 Android**

```powershell
$env:JAVA_HOME = "$env:USERPROFILE\.gradle\jdks\eclipse_adoptium-21-amd64-windows.2"
$env:ANDROID_HOME = 'C:\Users\H\AppData\Local\Android\Sdk'
cd D:\EndWork\mpfor200-final\MPfor200
.\gradlew.bat :app:assembleDebug --offline
```

**真机调试（USB 隧道，绕开防火墙）**

```powershell
adb reverse tcp:8000 tcp:8000
# 此时 App 里 apiBaseUrl 用 http://127.0.0.1:8000/
```

### 这次整理顺带修掉的一件事

工程原来放在 `D:\OSwork\200MP_最终交付包\`，**含中文**，AGP 会直接拒绝构建
（`Your project path contains non-ASCII characters`），当时靠
`android.overridePathCheck=true` 硬放行。现在路径改成 `mpfor200-final`，
这个开关已经删掉，并且实测 `:app:compileDebugKotlin` 通过。

---

## 本次整理做了什么

| 动作 | 明细 |
|---|---|
| 新建三个顶层目录 | `aliyun-plugin` / `kernelsu-modules` / `graduation-project` |
| 归类 | 12 个目录 + 18 个文件全部就位，顶层不再有散落文件 |
| 版本包分组 | 14 个 KernelSU zip 按模块分到 `releases\<module>\` |
| 删除 | 3 个空的 `pip-*` 临时目录（pip 安装中断的残留） |
| 验证 | Android 编译通过、后端 40 个测试通过 |
| 可还原 | 每个移动都记在 `_organize-manifest-20261110.txt` |

## 没有改动的东西

- 各模块内部文件一律未改名（`module.prop` 里的 `id` 与目录名强相关，改了会装不上）
- `mpfor200-final` 里的 `MPfor200/build`、`.gradle` 等构建产物原样保留
- `archives` 里的历史包一个没删