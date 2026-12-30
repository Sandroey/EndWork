# 首页与作品详情：图标来源及许可证

本次设计修改仅选用项目既有 AndroidX Compose Material Icons 图标，不引入新依赖，
不复制参考平台的图标路径、X 品牌、认证徽章、转发图标或 Apple 专有图标。现有底部导航
图标/顺序/动效完全不改。

## 已核对的依赖

- Gradle 现有声明：`androidx.compose.material:material-icons-extended`；Compose BOM
  `2026.02.01`。
- 本机已解析的 Android `material-icons-core-android` 与 `material-icons-extended-android`
  版本：1.7.8。未更改 BOM 或依赖声明。
- 具体选用 Material Rounded/Outlined 的评论、心形、收藏、浏览、分享、更多和位置等
  真有对应功能的内置 ImageVector；主要操作 24dp 光学尺寸、选中态保持对应实心版本，
  触控区尽量至少 48dp。无伪造数据与额外网络请求。

## 官方来源及分发义务

- Google for Developers, [Material Icons Guide](https://developers.google.com/fonts/docs/material_icons)：
  Material Icons 采用 Apache License Version 2.0，允许商业项目使用。
- Android Developers, [Compose Material Icons API](https://developer.android.com/reference/kotlin/androidx/compose/material/icons/package-summary)：
  当前既有 material-icons-extended 图标库的官方说明。本次沿用现库；不借机迁移依赖。
- Apache Software Foundation, [Apache License 2.0](https://www.apache.org/licenses/LICENSE-2.0)：
  可商业使用、修改和分发，但分发须随附许可证，保留适用版权/归属，若上游有 NOTICE
  则保留其适用声明，修改上游文件须声明修改；本次只调用现有库，没有复制或改写图标文件。

正式分发前由集成确认最终 APK/发布物随附相关依赖的 Apache-2.0 全文及适用 NOTICE；
本记录不是已完成全项目第三方许可证审核或正式发布的证明。如打包未保留，发布前补齐
相应官方许可文本与归属。本次未变更发布配置或引入外部资源。
