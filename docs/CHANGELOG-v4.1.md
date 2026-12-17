# Changelog — v4.1 (Android 2.1.0)

发布日期：2026-12-17

## 核心更新

### 1. 三层自适应 12.6MP Ultra HDR 管线（全品牌 Android 兼容、零机型硬编码）
- **CameraX 升级至 `1.5.3`**：解锁 `ImageCapture.OUTPUT_FORMAT_JPEG_ULTRA_HDR` 与 `ImageCapture.OUTPUT_FORMAT_RAW_JPEG` 双流标准能力。
- **三层运行时自动降级路由（`UltraHdrPipeline.kt` / `CameraScreen.kt`）**：
  - **Tier 1（优先，Android 14+ 且开放 `JPEG_R`）**：启用满血 `4096×3072`（12.58MP）硬件 10-bit Ultra HDR（`CAPTURE_MODE_MAXIMIZE_QUALITY` + `NOISE_REDUCTION_MODE_HIGH_QUALITY` + `EDGE_MODE_HIGH_QUALITY`），支持三流受限时自动切双流绑定；默认画幅无滤镜下直接原子零损落盘（完整保留 3A EXIF 与 `hdrgm:Version="1.0"` MPF 增益图偏移，按快门到落盘仅 ~0.7s）；启用滤镜、画幅裁切或数字变焦时同步几何变换并保留 `Bitmap.gainmap`。
  - **Tier 2（无硬件 `JPEG_R` 但开放 RAW 的设备）**：启用同步 16-bit RAW+JPEG 满血 12.6MP 显影，保留中灰自然反差与全分辨率高频细节，并在 Android 14+ 上由 16-bit 线性 RAW 超白高光余量纯软件合成标准 `android.graphics.Gainmap` 写入 Ultra HDR。
  - **Tier 3（低端机 / 模拟器兜底）**：优先硬件 `ExtensionMode.HDR`，否则平滑降级至 4 核线性 Guided 单帧宽容度增强。

### 2. 端云协同 + 离线双轨 16-bit RAW 夜景与真 DNG 显影
- **纯 Kotlin 16-bit Adobe DNG 解析器（`DngRawDecoder.kt`）**：零第三方 native 依赖，解析 TIFF/DNG（Strip/Tile、SubIFD、CFA `RGGB/GRBG/GBRG/BGGR`、`BlackLevel`/`WhiteLevel`、`AsShotNeutral`、`ColorMatrix1`），采用 `ByteBuffer.asShortBuffer()` 批量读盘与 4 核行并行 2×2 Bayer 超像素线性化，结合同瞬间参考 JPEG 锚定白平衡与原厂色彩，并内置无损 **16-bit RGB PNG 编码器**。
- **真·5 级 Mertens 多尺度拉普拉斯金字塔引擎（`MertensPyramidFusion.kt`）**：采用 Burt-Adelson 5 级金字塔曝光融合、4096 档 sRGB / 1024 档 `exp` 查表 LUT、4 核行条带并行、自适应黑位脚趾锚定与全分辨率高频细节注入，同时提供邻域抗噪平滑的多帧 16-bit 线性光对齐与严格三通道去鬼影合并。
- **夜景 ART 双轨协同与交互体验升级（`CameraTelemetry.kt` / `ExposureBracketing.kt` / `CaptureFxOverlay.kt`）**：
  - 自动档优先硬件 `ExtensionMode.NIGHT`；延长档（或无硬件夜视镜头）采用 3~5 帧 16-bit RAW 线性合并，支持 Apple 风格陀螺仪+加速度计双十字稳手瞄准器、环形倒计时、提前结束与拍完即刻恢复取景（后台无阻塞融合）。
  - **云端轨道（FastAPI `POST /api/ai/night`）**：新增 `backend/app/services/raw_night.py` 直接接收无损 16-bit PNG，经 OpenCV 4.11 C++ `cv2.createMergeMertens` + 暗部掩膜 `fastNlMeansDenoisingColored` + CLAHE/USM 精修并写入 `ai_process_records` 遥测审计表；断网、未登录或服务端不可达时零报错无缝降级端侧 16-bit RAW 金字塔出片。
- **HQ RAW 模式升级**：使用 `OUTPUT_FORMAT_RAW_JPEG` 同步将真正的 16-bit `.dng` 负片落盘至 `Pictures/BlackWhite/RAW/`。

### 3. 测试与真机实拍验证
- **自动化测试**：Android JVM 单元测试增至 **145 passed, 0 failed**（`CameraProPipelineTest.kt` 新增 16-bit GBRG DNG 解析与 16-bit PNG 编码、12 档暗室亮屏 Mertens HDR、多帧 16-bit 线性配准降噪及 RAW Ultra HDR 增益图测试）；后端新增 `backend/tests/test_raw_night.py`。
- **真机实测（`motorola edge 70` / SDK 37）**：
  - Tier 1 Ultra HDR 实拍产出 `4096×3072`（12.58MP）带 `hdrgm:Version="1.0"`（`GainMapMax=2.30045` / 4.93× OLED 高光激发、`google libuhdr v1.4.0`）成片，与原厂相机参数一致，按快门至落盘 `703ms`，1:1 裁切锐利无重影。
  - 16-bit RAW 夜景延长档实测完成多帧 DNG 线性融合及云端不可达时的无缝端侧离线降级落盘。
