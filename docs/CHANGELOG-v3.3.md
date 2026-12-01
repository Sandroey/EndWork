# v3.3 高像素拍摄（32 / 50 / 200 MP）

> 机型的 5000 万像素硬件通道被厂商锁死（CFA 包名白名单 + `signature|privileged` 权限），
> 第三方应用拿不到全分辨率读出。这一轮在**拿不到硬件**的前提下，把「高像素」做成
> 三档可选能力：端侧插值、多帧融合 + 学习型放大、再加一级插值。
>
> 核心结论先说：这三档提升的都是**感知清晰度**，不是真实光学分辨率。
> 论文与对外描述必须区分开，否则属于夸大。

验收状态：

| 项 | 状态 |
|---|---|
| 后端 pytest | ✅ **114 passed**（4.6s） |
| Android 编译 | ✅ BUILD SUCCESSFUL |
| 50MP 真机全链路 | ✅ 6144×8192 = 50.33 MP，约 90 秒 |
| 200MP 真机全链路 | ✅ 12288×16384 = 201.33 MP，约 93 秒 |
| AE/AWB 连拍锁定 | ✅ 已实现并随包安装（效果需实拍对比确认） |

---

## 一、为什么不能直出 50MP

实测（应用内 Camera2 能力探测）：

```
最大 JPEG               4096x3072（12.6 MP）
SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION  不支持
SENSOR_PIXEL_MODE                                   不可设置
REQUEST_AVAILABLE_CAPABILITIES_ULTRA_HIGH_RESOLUTION_SENSOR  无此能力位
```

而 `sensor.info.activeArraySizeMaximumResolution` 是 8208×6160 —— **传感器确实是 5000 万**，
只是 HAL 对非白名单包删掉了高分辨率流配置。

限制来自两处：

| 门锁 | 值 |
|---|---|
| `ro.camera.cfa.packagelist` | `com.motorola.coresettingsext, com.motorola.camera3, com.motorola.camera5, com.motorola.actions` |
| `com.motorola.camera.permission.CONTROL_CAMERA` | `protectionLevel = signature|privileged` |

改包名可以解锁**超广角副摄**（`vendor.camera.aux.packagelist`），但解不开 CFA 通道。

---

## 二、三档方案

| 档位 | 链路 | 耗时 | 细节来源 |
|---|---|---|---|
| **32MP** | 端侧 `Upscaler`：Lanczos3 + 降噪 + USM | 瞬间 | 插值，无新信息 |
| **50MP** | 连拍 6 帧 → 服务端配准 → 鲁棒融合 → ESPCN×2 | 约 90 s | 网络先验 |
| **200MP** | 同上 → Lanczos×2 → ESPCN×2 | 约 93 s | 网络先验（只放大一次） |

三档互斥，UI 一排按钮切换。50/200 依赖联网与服务端，32 可离线。

### 为什么 200MP 要加一级插值

两条路线都试过：

| 路线 | 做法 | 耗时 | 1:1 观感 |
|---|---|---|---|
| A | 网络 ×2 两次（12.6→50→200） | 29.9 s | 塑料感、融化 |
| B | Lanczos 到 50MP，再网络 ×2 一次 | 24.6 s | 较自然 |

每过一次网络，它都会按先验"编"一遍细节；第二遍是在编出来的细节上再编，误差累积。
所以 200MP 选 B：**中间那级用经典插值，网络只跑一次**。

---

## 三、服务端算法

### 1. 配准（`multiframe.estimate_shifts`）

相位相关（FFT + 汉宁窗 + 频域限带），峰值用**上采样 DFT 直接求值**做亚像素精化。

实测精度 0.02–0.05 像素。三个关键细节：

- **必须频域限带**（只留低频 1/4）。欠采样帧的高频是混叠出来的，相位不可靠；
  不限带时估计值会从 1 像素跳到 88 像素。
- **抛物线拟合不够**。0.1 像素误差在 2 倍放大下等于 0.2 个输出像素的模糊，
  会把超分增益吃光。
- 相位相关返回的是 `-s`（`frame(x) ≈ ref(x-s)` 时的相反数），采样坐标要用 `u - est`。
  符号搞反会让 PSNR 直接掉 8 dB。

### 2. 鲁棒融合（`multiframe.fuse`）

逐像素以**中值**为基准，偏差用 MAD 归一化后做 Tukey 双权重：

- 静止区域：各帧偏差都小 → 权重接近 1，等效平均（降噪）
- 运动/遮挡：少数帧偏离中值 → 权重迅速归零，不出重影

按条带（256 行）处理，50MP 也不爆内存。

### 3. 学习型放大（`learned_sr`）

OpenCV `dnn_superres` + ESPCN_x2（84 KB）。

- 实测 **10 MP/s**，50MP 输出约 6–10 秒
- **必须锁 opencv 4.x**：OpenCV 5 移除了 TensorFlow 冻结图导入器，
  `.pb` 模型会报 `model_proto.has_graph()` 断言失败
- **大图必须分块**：单次推理时 64 通道 × 8192 × 6144 ≈ 3.2×10⁹，
  超过 DNN 的 int32 形状上限（2.1×10⁹），报 `total(os[i]) is -1073741824`

---

## 四、客观评测

`backend/tools/bench_superres.py` 用真实照片造真值、模拟手持连拍，输出：

| 场景 | 单帧 Lanczos | 单帧 ESPCN | 鲁棒融合→Lanczos | **鲁棒融合→ESPCN** |
|---|---|---|---|---|
| 静态 · 低噪声 | 27.63 | **28.10** | 27.54 | 27.57 |
| 静态 · 高噪声(暗光) | 25.91 | 26.74 | 27.12 | **27.23 (+1.32)** |
| 有运动物体 · 低噪声 | **27.63** | 28.10 | 25.18 | 25.20 |

诚实结论：

1. **正常光线下多帧打不过单帧 ESPCN**（−0.53 dB）。手机输出是四合一求和的低通结果，
   帧间可利用的混叠信息本来就极少 —— 这是物理限制，不是实现缺陷。
2. **暗光下多帧优势明显**（+1.32 dB），因为 6 帧平均把噪声压到 1/√6。
3. **运动物体仍是短板**（−2.4 dB）。测试里故意让一半帧含大块运动物体，
   中值前提被破坏；真实连拍中轻微运动影响小于此。
4. **朴素多帧平均只有 24.6 dB**，比单帧还差 —— 不对齐直接平均会把混叠图案抹花。
   配准+融合能到 27.1 dB，说明**亚像素对齐才是关键贡献**。

---

## 五、踩过的坑

| 现象 | 真因 | 修复 |
|---|---|---|
| 6 帧传完就卡死、无任何报错 | OkHttp 默认读超时 30 s < 融合 60 s | 读到 600 s |
| 切后台后流程静默中断 | `rememberCoroutineScope` 随 composition 取消 | 改应用级 `SupervisorJob` 作用域 |
| 接口报 50MP、落盘却是 12.6MP | `store_image` 固定按 `FULL_LONG_EDGE=4096` 缩放，且返回入参尺寸 | 加 `long_edge=0`，返回实际落盘尺寸 |
| 50MP 解码即崩 | 6144×8192 的 ARGB_8888 要 201 MB | 下载走字节直接写 MediaStore |
| 200MP 推理报 `total(os[i])` 为负 | DNN int32 形状溢出 | 分块推理（1024 + 16 边距） |
| 连拍 1 秒/张 | `CAPTURE_MODE_MAXIMIZE_QUALITY` 每张清空流水线做 HAL 多帧合成 | 改 `MINIMIZE_LATENCY` |
| 帧间曝光/色温漂移 | 未锁 AE/AWB | 连拍前锁 `CONTROL_AE_LOCK` / `CONTROL_AWB_LOCK` |

---

## 六、已知限制

1. **连拍约 1 秒/帧**，6 帧要 6 秒。瓶颈是 12.6MP JPEG 编码 + CameraX 每次重建拍摄管线，
   在 CameraX 框架内降不下来。真要到 0.2 秒/帧必须改 Camera2 `captureBurst`。
2. **拍文字不如单帧**。文字是硬边缘，多帧的插值模糊与中值加权会磨圆边缘，
   而它又拿不到任何分辨率增益。后续可做「细节注入」（低频用融合、高频取参考帧）。
3. **连拍太快反而降低增益**。亚像素信息来自手持抖动，总时长压到 1 秒内位移会不足。
4. 200MP 成品 10–11 MB，手机相册加载慢。

---

## 七、接口

```
POST /api/ai/superres
{
  "image_urls": ["...", "..."],   # 2~12 帧，尺寸必须一致
  "model": "espcn",               # espcn / fsrcnn / none
  "target_mp": 50,                # 50 或 200
  "robust": true,
  "sharpen": 0.0,
  "quality": 92
}
→ { output_url, width, height, megapixels, frames, model, shifts, elapsed_ms }
```

依赖（`requirements.txt` 已补）：

```
numpy>=1.26
opencv-contrib-python-headless==4.11.0.86   # 锁 4.x，见上文
```

模型文件放 `backend/models/`：`ESPCN_x2.pb`（84 KB）、`FSRCNN_x2.pb`（38 KB）。