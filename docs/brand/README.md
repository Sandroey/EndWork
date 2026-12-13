# 「留白 / NEGATIVE SPACE」App 图标与组合标

> 更新：2026-12-13（v2 · 彩色丝带缺角取景框 + 四芒 AI 星光）。承接初版「留白」缺角取景框基因，转为纯净浅色底与多色渐进丝带，并与 AI 智能图像处理及液态玻璃视觉统一。

![母版 1024](icon-master-1024.png)

## 0. 组合标（图标 + 中文名 + 英文名 + 标语）

给启动页 / 关于页 / 文档用的横向版式；商店图标与桌面图标仍以正方形那版为准。

| 浅色底 | 深色底 |
|---|---|
| ![组合标浅色](logo-lockup-light.png) | ![组合标深色](logo-lockup-dark.png) |

- 中文名用 微软雅黑 Bold 132px，英文名逐字拉开字距（+18px）压成一行疏排，
  和中文的块面形成"重 / 轻"对比；slogan「记录每一束光」取 `Brand.SLOGAN`。
- 深色底上给图标补一圈 26/255 的白色描边，避免深图标糊进深背景。

## 1. 概念

一个**彩色丝带构成的缺角取景框**：圆角方框在右上角留出缺口，一颗蓝金渐变的四芒 AI 星光从缺口处跃出；框内保持纯净留白。

- **缺角取景框**＝摄影与「留白」负空间；**四芒星光**＝AI 智能处理与 Agent 能力；**纯净瓷白底**＝与当前浅色极简信息流、串文详情页和液态玻璃配色一脉相承。
- 相比框内再塞入镜头的方案，保持中心留白既贴合品牌名「留白 / NEGATIVE SPACE」，又在小尺寸桌面与圆形蒙版下具备更强的呼吸感与辨识度。

## 2. 规格与自适应安全区

| 元素 | 数值 |
|---|---|
| 源母版 | `docs/brand/icon-source-2048.png`（2048×2048，抠图去白边抗锯齿） |
| 画布 | 108 × 108 dp，前景标识占比 **46.5%**（约 50dp），全部落在中心 **72dp 可视区 / 66dp 安全区**内 |
| 可视区占比 | 约 70%（与 Google/Material 桌面图标视觉重量一致，圆形与超椭圆蒙版均不裁切四角与星光） |
| 背景层 | 瓷白线性微渐变 `#FFFFFF → #FBFCFE → #F5F7FA` |
| 单色层 | Android 13+ 主题图标同步更新为「缺角圆角框 + 右上四芒 AI 星光」纯白剪影 |

## 3. Google Play 图标规范核对

| 规范要求 | 本图 |
|---|---|
| 尺寸 512 × 512 | ✅ `play-store-icon-512.png`（512×512） |
| 32-bit PNG | ✅ 8bit/通道 RGB，PNG |
| 不带透明通道 | ✅ 模式 `RGB`（无 alpha） |
| 单文件 ≤ 1024 KB | ✅ 55.6 KB |
| 不要自带圆角、不要投影、不要留白边 | ✅ 满幅方形，图形直接铺到底；系统的圆角/异形裁切由商店端负责 |
| 图形居中、安全区留白 | ✅ 主体落在中心 72dp（≈ 画布 2/3）内，任何遮罩都不切主体 |

Play 后台直接上传：`docs/brand/play-store-icon-512.png`。

## 4. Android 自适应图标

| 层 | 文件 | 说明 |
|---|---|---|
| 背景 | `res/drawable/ic_launcher_background.xml` | 瓷白微渐变背景 |
| 前景 | `res/mipmap-{m,h,x,xx,xxx}hdpi/ic_launcher_foreground.png` | 无白边 RGBA 彩色丝带取景框 + AI 星光（108/162/216/324/432px） |
| 单色 | `res/drawable/ic_launcher_monochrome.xml` | Android 13+ 主题图标：缺角框 + 四芒星纯白剪影 |
| 装配 | `res/mipmap-anydpi/ic_launcher.xml`、`ic_launcher_round.xml` | 三层引用 |

安全区预览（full-bleed 108dp / 圆形遮罩 / 圆角方形遮罩）：

![自适应预览](icon-adaptive-preview.png)

## 5. 各尺寸

![尺寸对照](icon-size-sheet.png)

旧版（API 26 以下启动器兜底）图标也一并重画了：`mipmap-{m,h,x,xx,xxx}hdpi/ic_launcher.png` 与 `ic_launcher_round.png`（48/72/96/144/192），原来的模板 webp 已删除，避免同名资源冲突。

真机（motorola edge 70，圆形遮罩）上的系统应用信息页：

![真机](device-app-info.png)

## 6. 文件清单

| 文件 | 用途 |
|---|---|
| `play-store-icon-512.png` | Play 商店上架图标（512、无 alpha、55 KB） |
| `icon-master-1024.png` | 母版（1024，可再缩其它尺寸） |
| `icon-round-512.png` / `icon-squircle-512.png` | 圆形 / 圆角方形预览（带 alpha） |
| `icon-adaptive-preview.png` | 自适应图标三种遮罩对照 |
| `icon-size-sheet.png` | 512→24px 尺寸对照 |
| `logo-lockup-light.png` / `logo-lockup-dark.png` | 横向组合标（浅底/深底） |
| `device-app-info.png` | 真机系统页截图 |
| `render_icon.py` | 一键重出以上全部栅格图 + 各密度 mipmap |

## 7. 重新生成

```powershell
# 依赖：Pillow、numpy（D:\anaconda\python.exe 自带）
D:\anaconda\python.exe docs\brand\render_icon.py
```

脚本会直接覆盖 `docs/brand/*.png` 和
`project/MPfor200/app/src/main/res/mipmap-*/ic_launcher*.png`。
矢量层（`res/drawable/ic_launcher_*.xml`）不在脚本里生成，改几何时两处一起改。

## 8. 顺带改的

- `res/values/strings.xml` 的 `app_name`：`MPfor200` → **留白**（桌面图标下方的名字）。
- 删除 10 个模板 webp（原先是 Android Studio 默认的绿色机器人图标 + 网格背景），换成上面这套。