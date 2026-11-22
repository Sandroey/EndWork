# 「留白 / NEGATIVE SPACE」App 图标与组合标

> 定稿：2026-11-16。做完 App 名从 `MPfor200` 改成「留白」之后的第一版正式图标。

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

一个**没有画满的取景框**：圆角方框在右上角缺了一整段圆弧，一颗青色的小太阳正从缺口里溢出去；框内空着。

- **取景框**＝摄影；缺口＝留白；**太阳**＝主体/光；留白＝被让出来的那部分画面。
- 与 App 的深色墨底（`#050506`）、品牌青（`#00D2FC`）同源，和详情页的液态玻璃是同一套气质。
- 图形只用两种元素（一条折线 + 一个圆），小到 24px 仍然读得出"一个缺口方框 + 一个亮点"，这是短别名图标能活下来的下限。

## 2. 几何规格（108×108 设计稿坐标）

| 元素 | 数值 |
|---|---|
| 画布 | 108 × 108 dp，内容全部落在中心 **72dp 安全区** 内 |
| 取景框外框 | `x 30…78`，`y 30…78`，圆角半径 11 |
| 描边 | 5.6，圆头端点，白色自上而下 `#FFFFFF → #C2CEDC` |
| 缺口 | 顶边画到 `x=57` 为止、右边画到 `y=51` 为止，右上角整段圆弧不画 |
| 太阳 | 圆心 `(70, 37)`，半径 9，径向渐变 `#A8FCFF → #40E6FA → #00ACE0` |
| 柔光 | 圆心同太阳，半径 24 的径向渐变（`#5A00ACE0 → 透明`） |
| 背景 | 墨底 `#0D0F15 → #06070B → #040508`；右上 `(77.8, 30.2)` 半径 60 的青色光晕 `#3D00D2FC` |

矢量层（`res/drawable/ic_launcher_foreground.xml`）与栅格图（本目录脚本）使用**同一组数字**，改一处必须同步改另一处。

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
| 背景 | `res/drawable/ic_launcher_background.xml` | 墨底线性渐变 + 右上青色径向光晕 |
| 前景 | `res/drawable/ic_launcher_foreground.xml` | 取景框（渐变描边）+ 太阳（径向渐变）+ 柔光 |
| 单色 | `res/drawable/ic_launcher_monochrome.xml` | Android 13+ 主题图标：只用白色剪影，由系统着色 |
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