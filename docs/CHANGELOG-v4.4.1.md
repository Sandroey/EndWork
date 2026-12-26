# v4.4.1 · 稳定完整基准验收记录

- Android 2.4.1 / versionCode 16
- 2026-12-26，本地构建和独立验收记录；实际发布以 GitHub Release 为准。已发布的 v4.4 / 2.4.0 / code15、历史文档及标签保留。
- 源码基点：`aba802be4b4da236c9c1f89c6e375cf105f5d923`（正式 v4.4）。
- 整合源码提交：`3a857a70d94f8b6069d2476cb4759234bc5354f4`。31 路径白名单（30 个 Android 源码/资源/测试路径 + 1 份登录素材来源说明），源自已验证综合候选 `5e643130f2b1e7f866cd05edb442892b4c818050`；整体 `app/src` tree 与该候选完全相同，保留 v4.4 的 C01、已有文档及后端源代码。

## 本次补齐

- Save Only：保存结果/失败与重试状态闭环，旧会话结果不误报为当前成功。
- 登录/注册：原创静态摄影示意素材、欢迎/上滑/表单布局、唯一游客入口及显式返回，认证机制不变。来源见 [LOGIN-UI-ASSETS](LOGIN-UI-ASSETS.md)。
- UI polish：会话清空确认与同会话写入失效保护；玻璃交互可访问性和主题可读性优化。
- 不纳入仍待隐私门禁复验的 M1 工作流及尚未接生产的 G01 离线契约。无新增生产 API/DB/权限、付费模型或真实外发。

## 当前验收状态（实际范围）

- 源码：精确31路径、apply --check、逐 blob 和全 app/src 树一致；旧主线文档、版本历史和标签保留。
- 后端：源代码未变，本轮 8 个纯节点独立 guard 通过（8 collected / 8 passed，guard_hits=0，0.67s）；其余 228 项未重跑。v4.4 的 236 是历史结果。
- Android：本机既有 Gradle 9.4.1/JDK 21/SDK 37，`--offline --no-daemon --no-configuration-cache --no-build-cache -Pandroid.builder.sdkDownload=false`；全量 `:app:testDebugUnitTest --rerun :core:testDebugUnitTest --rerun` 38 个 XML、**241/241**，0 失败/错误/跳过，1m45s 成功，core NO-SOURCE。随后 `:app:assembleDebug :app:assembleDebugAndroidTest` 65s 成功；后者仅编译打包，74 个测试注解未运行，非真机验收。
- 主 APK：`app/build/outputs/apk/debug/app-debug.apk`（501,052,611 bytes），SHA256 `8A3C41BD6225F527BA5572277745F0A6E797F3DD1C8863E4E9E51B37C712936C`。包名 `com.motorola.camera3`，2.4.1/code16，min28/target36/compile37；签名 v2 通过、单证书 SHA256 `d6ec8ee1651ba177ca82faa6aaa0bec90f05f999d1ec437c817bc7a7c3fff907` 同 v4.4，18 行权限清单与旧版完全一致；四个 ABI（arm64-v8a、armeabi-v7a、x86、x86_64）；23 个 DEX 含 C01/Save/Login/UI 关键类，六张原创示意图齐，未纳 M1。
- 测试 APK：3,483,463 bytes，SHA256 `4E6E7DD0922FFB44EEA9ED63F10E91660841BD885FA081CD3BF0D111F6960FC4`，同签、`com.motorola.camera3.test`，target `com.motorola.camera3`，AndroidJUnitRunner。独立 QA 只读复核全部 JVM XML、两个 APK 及源码/权限/签名，不重复冷构建。历史 v4.4 的 207 JVM/443 不是本轮新证据。
- 本轮不进行真机安装、真实拍摄/相册、真实账号认证、发布或付费 API 检验；真实使用效果仍需另行用户审阅。此前综合包 code14 的限定 49 项及安装证据单独保留，不能直接替代 code16 候选验收。
- 回退：保留旧 v4.4 与综合候选；若未来安装 code16，普通 Android 覆盖安装可能不允许 code14/15 降级，需独立同 code16、同包同签、已验收的旧功能回退包。回退包另行保存、不上传、不安装。

## 发布门禁

完成独立验证和候选审阅，提交/合并/上传/发布及任何设备动作须按用户授权分别执行。在获最终批准前，当前分支仅为本地候选。


### 同码旧功能回退候选（已准备，未安装/未发布）

独立本地回退提交 `18e1beac43d50ae7e4047e696d14afc081075934`（父 v4.4/aba802b，只调整 Android 2.4.0-rollback/code16，旧 `app/src` 树等于 v4.4）。离线 assembleDebug 1m58s 成功，APK 500,391,789 bytes，SHA256 `660C017473527F50FDD9854DD94285888AF3AA2CBD42DE5F04CF3AF4BFFDB8F5`；包名、code16、v2单签证书、权限18行、四ABI与主候选一致。已经独立复制保存并校验哈希。主候选与旧综合 code14 恢复点同样独立保存。回退包未重新跑旧版全207项、未在设备验证数据迁移或覆盖安装，也不会作为本次 Release 资产上传；未来仅用户需要且设备/签名/版本/哈希均复核后才考虑普通 `install -r`，不卸载/清数据/强制降级。
