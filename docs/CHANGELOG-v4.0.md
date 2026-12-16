# Changelog — v4.0 (Android 2.0.0)

发布日期：2026-12-15

## 核心更新

### 1. 相机页面全面重构（iPhone 专业拍摄交互 + Liquid Glass）
- **全新取景与交互层级（`CameraUiRedesign.kt` / `CameraScreen.kt`）**：
  - 顶部栏重构为「闪光灯 | 可变选项胶囊（像素 / 滤镜 + 全部非默认参数动态徽章）| AI 开关」；
  - 取景器采用大圆角预览框，底部悬浮变焦药丸支持轻点切焦（`.5` 无缝切超广角物理镜头）与横向拖拽唤出**半圆弧对数刻度盘**；
  - 快门控制区上移独立模式切换条（拍照 / 智能构图 / 人像），下方对称排布「实时相册圆形缩略图 | 双环快门 | 3×2 圆点参数展开按钮」；
  - 新增磨砂液态玻璃 **3×3 参数面板**（顶部增设「画幅」「模式」双快捷胶囊及「保留未裁切原图」开关）与 **底部选项选择框**（居中大字当前值 + 自动居中横向列表 + 功能释义）。

### 2. 120× 超长焦变焦系统与画中画定位雷达
- **0.5× ~ 120×（13MM ~ 3120MM）对数弧形刻度盘**：
  - 主停靠点覆盖 `0.5 / 1 / 2 / 5 / 10 / 30 / 120`，滑动伴随 6ms 棘轮微震与主焦段磁吸卡点；
  - 拖动刻度盘期间数字裁切动画收敛至 90ms，高倍率跟手丝滑。
- **超长焦画中画定位雷达（`ZoomPipRadarOverlay`）**：
  - 倍率 ≥ 10× 时取景框右上角自动浮现画中画视野雷达，外框标注 1× 原始取景范围，金色内框实时反比缩放并展示当前倍率与等效焦距（最高 `3120MM`）。

### 3. Clean-Room 计算摄影七大核心模块（Hassle-Kam 算法移植与架构重构）
- **画幅比例系统（`camera/config/CameraProSpecs.kt`）**：
  - 支持 `4:3 中画幅`、`65:24 XPAN`、`3:2 胶片`、`1:1 方形`、`16:9 宽屏`、`FULL`；
  - 取景器实时绘制电影暗幕裁切遮罩与四角金标（`AspectRatioMaskOverlay`），支持无拉伸中心裁切与可选同步保留未裁切原图；新增 `DeviceBlacklistStore` HAL 硬件降级持久化黑名单。
- **FAST 极速抓拍管线**：
  - 110ms 非阻塞瞬时快门黑帘 + 有界异步落盘队列（`Channel(capacity = 4, DROP_OLDEST)`），支持高频连拍不卡取景器。
- **HQ 高质量多帧融合 + Starlet 空洞小波精修（`SceneAnalyzer.kt` / `BurstFusionEngine.kt`）**：
  - 新增端侧 EV100 四档滞回场景分级、中心 ROI 拉普拉斯锐度评估与 Immerkaer MAD 噪声估计；
  - 连拍期间锁 AE/AWB 并关闭 HAL 硬件降噪/涂抹锐化 → 锐度优选基准帧 → 粗到精 4-DOF 相似变换配准 + `EXP_LUT` 抗鬼影加权融合 → 3 尺度 Starlet À Trous B3 样条小波精修；
  - 50MP / 200MP 服务端异步超分连拍同步复用锐度优选策略，自动将最清晰帧排在首位上传。
- **夜景 ART 流式线性光累加引擎（`NightStreamSession.kt`）**：
  - 预计算 `LIN / ENC` 线性光查表，单帧解码累加后立即回收，恒定低堆内存防 OOM；
  - 结合陀螺仪手持稳定度动态规划帧数与曝光增益（`NightPlan`），质量门控自动拒收严重糊帧与大位移帧，并以 `KEY=0.06 / KNEE=0.80 / KAPPA=1.20 / WB_STRENGTH=0.25` 保留夜景暖光氛围、防止灯牌死白。
- **HQ RAW 探测与线性域局部 HDR（`RawDngPipeline.kt`）**：
  - 运行时检测 `REQUEST_AVAILABLE_CAPABILITIES_RAW` 并提供标准 `DngCreator` 16-bit DNG 导出；
  - 纯 Kotlin `RawLocalHdr`（行归一化 CCM + O(N) 自导向滤波局部宽容度 + 单调高光防青/洋红断层滚降），无 RAW 权限机型平滑降级至线性高宽容度显影。
- **LiveArt 动态照片 / Google Motion Photo v2（`MotionPhotoEngine.kt`）**：
  - 前后 3 秒低内存环形帧缓冲（`LiveFrameRingBuffer`）+ CDF 累积分布直方图 3×256 影调同步 LUT（`CdfColorSync`，消除动静跳色）+ `MediaCodec` H.264 编码 + Google Motion Photo / MicroVideo XMP APP1 段注入（严格在 EXIF 写入之后追加 MP4 尾流）。
- **暗房负片显影 AGSL 着色器与多阶段 HUD（`CaptureFxOverlay.kt`）**：
  - Android 13+ 原生 GPU `RuntimeShader`（`NEGATIVE_DEVELOP_AGSL`）实现胶片负相反转、暖琥珀片基与液态扫光动效（850ms 保底显影 → 中性灰过渡 → 330ms 阻尼弹簧飞入左下角相册缩略图），低版本自动降级 `ColorMatrix`；
  - 配套 HQ 五柱状扫光 HUD、夜景 ART 冷暖双光晕倒计时圆环与防跳动追赶式进度胶囊，并与 XPAN 等宽画幅遮罩 1:1 像素对齐。

### 4. 测试与真机验证
- **自动化单元测试**：新增 `CameraProPipelineTest.kt`（9 组核心算法测试：XPAN/方形画幅几何裁切、EV100 迟滞分级与锐度排序、多帧配准融合降噪方差验证、Starlet 小波、夜景糊帧拦截与规划、RAW CCM 行归一化与局部 HDR、CDF 同步与 Motion Photo XMP/MP4 尾流偏移校验），Android JVM 单测共 **136 passed, 0 failed**（叠加后端 `pytest` 181 passed，全栈 **317 passed**）。
- **真机实测（`motorola edge 70` / Android 16 / `com.motorola.camera3`）**：完成 APK 构建安装及多场景截屏实测（`120× / 3120MM` 弧形刻度盘 + 画中画雷达、`65:24 XPAN` 实时暗幕取景、参数面板双胶囊入口、AGSL 暗房负片显影与成片保存），`logcat` 零报错。

### 5. 增量优化（2026-12-16：50MP/200MP 提速增锐、满血 12.6MP HQ 与 Seedream 5.5 切换）
- **50MP / 200MP 超分算法重构（提速 6~12×、显著消除手持发糊）**：
  - `multiframe.py` 升级为 **锐度门控 + 两级金字塔 ECC 欧氏仿射配准（平移+微旋补偿）+ C++ SIMD `INTER_LANCZOS4` 锚定抗鬼影融合**（12.6MP 4 帧由 ~30s 降至 ~2.1s），并新增 Y 通道 Sobel 门控多尺度细节精修（零色边、平坦区零增噪）；
  - `learned_sr.py` 引入线程安全模型实例池与 6 线程分块并行 `ESPCN_x2` 推理（12.6MP→50MP 由 ~9.4s 降至 ~3.3s）；
  - `routers/ai.py` + `images.py` 修正 200MP 放大顺序（先原生融合图跑 ESPCN×2 得锐利 50MP，再 Y 通道细节精修 + 二阶段 SIMD `INTER_LANCZOS4`×2 + 分条带微锐化），并新增 `store_bgr_fast` 单次 libjpeg-turbo 写盘（消除 200MP 双重编解码 ~25s 延迟）；
  - 手机端 `captureHires50` 优化为 4 帧高速连拍（同步关闭 HAL 降噪涂抹）+ 端侧锐度剔除糊帧 + 协程并发上传，新增 `test_superres_opt.py` 4 组单测（后端 `pytest` 增至 **185 passed**，双端共 **321 passed**）。
- **HQ / 夜景 ART / 实况满血 12.6MP 输出**：
  - `BurstFusionEngine.kt` 新增流式定点 `StreamSession`（5-bit `ShortArray` 累加器）并将 Starlet 空洞小波改造为 512 行分条带处理，峰值堆内存压降至 ~180MB；HQ、夜景 ART 与实况照片全部解锁满血 `4096×3072`（12.6MP）原生解码与输出。
- **生图 / 修图大模型统一升级至 Seedream 5.5 按量付费**：
  - `config.py`、`genimg.py`、`agent_edit.py`、`routers/ai.py` 及 `.env.example` 统一切换为火山方舟 `/api/v3/images/generations` 与 `doubao-seedream-5-5-261028`（兼容旧 5.0 别名映射）。
