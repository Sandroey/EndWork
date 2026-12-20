# Changelog — v4.2.1 (Android 2.2.1)

发布日期：2026-12-20

小版本更新（包含自 `v4.2` 以来的相机滤镜、夜景精修、人像景深与 AI 动效迭代）。

## 核心更新

### 1. 人像模式实时虚化、焦段/光圈控制与商业精修
- **人像分割与模拟景深（`PortraitDepth.kt`）**：接入 `com.google.mlkit:segmentation-selfie:16.0.0-beta6`，支持等效 `35mm`（全身）/ `50mm`（半身）/ `85mm`（面部）焦段裁切、`f/1.4 ~ f/8.0` 连续模拟光圈滑杆及前景/背景焦平面选择。
- **实时预览与控制界面（`PortraitLivePreview.kt` / `CameraPortraitUi.kt`）**：人像模式下提供实时虚化预览与轻量化焦段、光圈控制 UI。
- **快门快照商业人像精修提示词（`PortraitRetouch.kt`）**：根据快门瞬间的焦段、光圈与焦平面生成针对性精修约束，保留发丝、毛孔、指缝、自然投影与原有光源方向。

### 2. 相机 AI 动效与云端滤镜/调色链路优化
- **相机 AI 处理动效（`CameraAiMotion.kt`）**：基于 AGSL `RuntimeShader` 实现相机 AI 增强状态动效与平滑过渡。
- **云端滤镜与调色融合（`CloudCameraFilter.kt` / `CloudToneMerge.kt`）**：优化云端调色结果与原图细节融合表现；同步包含此前 `b583a18` 中新增的实时滤镜预览（`CameraFilterPreview.kt`）、风格目录（`CameraLookCatalog.kt`）、本地夜景影调精修（`LocalNightTone.kt` / `NightPolish.kt`）及连拍稳定性优化。

### 3. 测试覆盖补充
- 新增单元与真机测试：`PortraitDepthTest.kt`、`CameraAiMotionTest.kt`、`CameraAiMotionDeviceTest.kt`、`CameraFilterDeviceTest.kt` 扩充及 `CompositionScreenTest.kt` 更新。
