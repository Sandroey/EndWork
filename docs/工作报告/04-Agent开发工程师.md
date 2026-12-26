# Agent 开发工程师｜工作报告

## 2026-12-26 15:19（UTC+08:00）｜M0 接管、Save Only 修复
- **主责：** Agent 开发工程师；本轮采用 GPT-6.2 Astra / Ultra。正式题目《基于智能图像处理和智能Agent的移动应用开发与实现》。
- **接管审阅：** 远端基点 a990ac3，仅只读核对计划与 Agent 代码。旧 C01 的重试接受条件会误采纳 80→60→65；正式本地工作树已见针对 C01 的未提交 step quality gate 改动，本岗未编辑、提交或执行该工作树的 C01 测试，不将其记作已验收。
- **实现：** 独立工作树 H:\MP_down\EndWork-dot-save-result，分支 dot/m0-save-result，基点 a990ac3，Agent 本地提交 **5edd9b70c3602c69cc7d7e32146ce0b24ea65b76**。只改 AgentOrchestrator.kt 的保存段、新增 SaveOnlyCompletion.kt、SaveOnlyCompletionTest.kt。保存器返回 null/空白或非取消异常时，save_gallery 标 FAILED，savedOnly=false，savedUri=null，状态回 AWAITING_CONFIRM，保留现有预览和断点，不写 saved 成功审计，不自动重试。非空 URI 才 DONE，保持旧成功清理和审计；publish 分支原有行为不变。取消异常向外传播。
- **实测：** 本地 JDK 21 / Gradle 9.4.1 缓存，命令 `./gradlew.bat --offline --no-daemon --console=plain :app:testDebugUnitTest --tests 'com.example.mpfor200.agent.SaveOnlyCompletionTest'`；BUILD SUCCESSFUL（1m 3s），5 tests、0 skipped、0 failures、0 errors。覆盖 null URI、blank URI、saver 异常、有效 URI、取消传播；各场景单次 fake saver 调用。证据：独立工作树 `project/MPfor200/app/build/test-results/testDebugUnitTest/TEST-com.example.mpfor200.agent.SaveOnlyCompletionTest.xml`，时间戳 2026-12-26 07:17:11 UTC。暂存文件范围与 git diff --cached --check 已核对；提交后独立工作树 clean。
- **边界/风险：** 定向纯 JVM fake 测试仅证明 saver 结果契约，不代表真实 MediaStore 文件可读、真机或即梦已验收。Save Only 仍可能执行既有云端精修；失败后手动再次保存可能重复调用已付费处理。当前缓存预览最长边 2560，不能代替全分辨率结果；不自行新增持久化导出或改变外发权限/发布契约。旧 preview success 审计语义另由 G02 处理。本轮未调用真实即梦或模型、未操作手机或外网、未改正式源码，未合并/推送；正式 GitHub 操作须由何先生审批。
- **交接/下一轮：** 已通知前端在同一分支衔接失败提示及按本次 jimeng_polish 实际结果区分成功精修/本地保存。由测试岗交叉验收 fake 及 UI；真实 Gallery 回读/即梦由用户手测。C02 等 G01 v1 跨端契约评审，优先端侧任务级禁止外发、聊天→相机→结果页传 task_id 和 revision，离线规则/假传输。严格本地用例验证恢复联网及下一轮正常聊天后仍不得夹带本地任务原文或摘要。计划和进度由产品经理统一维护、08–23 点每小时汇报，夜间只记录。

## 2026-12-26 15:58（UTC+08:00）｜M1 C02a 本地任务基座
- **审批与范围：** 何先生已批准 M1 本地闭环 C02/J01，产品经理确认独立工作树 H:\MP_down\EndWork-dot-m1-local / dot/m1-local-photo-task，基点 5b9dfe96e9da7f8d3827022456d2e764d4fd0ebe。仅 agent/task/ 与同包 JVM tests；不更改 Chat、CameraScreen、现有网络/API/DB、真实模型/发布、登录、正式 Plan。参照固定 G01 d52741df8b327cf82927f815c77d15ffe3f0c1ee 的 task schema、policy matrix、tool registry、local_market 合成 fixture，不合并 G01。
- **本地提交1（87a109e398f7ba9fcf9c4c7d23ea3ca16e926acb）：** PhotoTask/PhotoTaskRecord、LocalTaskIntentParser、PhotoTaskPolicy、两组测试。任务结构、严格本地 policy、不可变工具列表、按 owner/task/revision/generation/shot/run/version 冻结操作；版本父链、重新规划/回退/取消禁止迟回，保存需可信UI绑定与持久 claim、可读回执才 SAVED，失败保留版本、已消费批准不得再用。显式拒网与只存手机分离；狭窄文本规则，未知保护/含糊/云端要求只在本机澄清；历史独立封装，普通聊天不应读取。列出的所有任务级网络操作拒绝且 fake transport 不触发。首轮 Gradle 43s，10项通过。
- **本地提交2（acccf0c5ac08f0feac9a125e4a6ffa996eac8a52）：** StrictTaskJson、PhotoTaskCodec、PhotoTaskRecordCodec、PhotoTaskStore、两组测试。使用项目已有 Moshi 1.15.0，严格 token/重复字段/未知键/缺失与空授权/版本校验；合法云 shape 可分类但 M1 store 禁止。原子同目录 temp/fsync/ATOMIC_MOVE；失败保留老记录，不使用非原子兜底；跨实例单进程 CAS，owner/路径/大小/UTF-8/损坏记录拒绝。显式空或不存在 extra 不得降级，只有不存在 task extra 才 legacy。原话仅本地记录，task wire 不含 owner/history/确认回执。事件编号本地单调记录，非完整 G01 event runner。
- **实测证据：** 已有 JDK 21/SDK/Gradle 缓存；第二轮 `./gradlew.bat --offline --no-daemon --console=plain :app:testDebugUnitTest --tests 'com.example.mpfor200.agent.task.*Test'` BUILD SUCCESSFUL（13s）。19项通过（parser3 / policy7 / codec5 / store4，各0 failures、0 errors、0 skipped）；独立工作树 `project/MPfor200/app/build/test-results/testDebugUnitTest/TEST-com.example.mpfor200.agent.task.*Test.xml`，2026-12-26 07:58:06 UTC。两次暂存差异均逐路径核对且 diff --cached --check 通过；HEAD acccf0c clean。两轮测试分时使用共享Gradle缓存。
- **尚未覆盖/风险：** Gate、parser、history、store 仅纯本地内核与 synthetic fake；未接到真实 Chat → Camera → result、现有 API/preview/ASR/日志/后台 worker，也未做真机零请求、Gallery 读回或生产兼容。不将 19 项视为 G01 Python 102 例全契约同构或 J01 端到端验收。规则只支持 M1 目标，改口需显式任务卡 revision，未知限制澄清；已claim的未知结果恢复不自动重复执行。原子存储依赖设备文件系统支持 ATOMIC_MOVE（否则失败保留旧状态），实际 Android 应用建议 noBackupFilesDir 以防本机任务/历史随系统备份外发。
- **交接：** 架构/测试/后端和PM已获 API/commits/证据。C02b 接线需先本地 preflight 再旧聊天/历史路径，明确 local history 隔离，Intent hasExtra 区分 null/缺席，读取当前 scope；C02c 执行器接 gate/claim/saver，真实 side-effect 入口和恢复/取消/假传输全路径零尝试及相册读回仍待交叉验收。真实即梦由用户手测。本轮没有设备、真实模型、外部网络、生产接口请求；未merge/push，未修改正式代码/Plan。

## 2026-12-26 16:03（UTC+08:00）｜C02a QA 隐私词修订
- QA 静态发现初轮预检漏判中文“别发到网上／不许外传／不许上传／不能上传／不要传到服务器／仅在设备内处理／拍照不允许发送到服务器”以及英文 “do not upload this photo”，尚未接旧 sendChat，无证据实际外泄。PM确认已批准范围内小修。
- M1 独立分支本地提交 **289303a6fc51ae0d64f55ae0300473081286e58c**；仅 LocalTaskIntentParser.kt 与 LocalTaskIntentParserTest.kt。扩展否定同义词、外传/设备内/服务器/照片约束与保守英文识别，未知、条件和英文不完整意图为本机 Clarify，非普通聊天；目的地与网限仍分离；正常非任务聊天正控和强制本机入口分开。
- 登录候选打包完成释放 Gradle 后串行执行 `./gradlew.bat --offline --no-daemon --console=plain :app:testDebugUnitTest --tests 'com.example.mpfor200.agent.task.*Test'` BUILD SUCCESSFUL（10s），**21/21通过**（parser5/codec5/policy7/store4，0跳过/失败/错误）；XML 时间戳 2026-12-26 08:03:02 UTC，独立工作树的 app/build/test-results/testDebugUnitTest 中对应四份测试 XML。两个新增 parser 组覆盖 QA 七例及更多反例/普通聊天正控；暂存两文件路径及 diff --cached --check 已核对，提交后 clean/index 空，通知 QA 独立复验。
- 保留限制：词表/正则非完整自然语言理解；显式任务或隐私疑似输入需前端在普通历史和联网前调用预检，新任务入口 force 本机。真正跨轮历史隔离、发送前探针、队列状态及实际保存回读尚待 C02b/c/J01。本轮未操作设备、真实网络/模型、生产数据、UI或其他工作树源码，未合并/推送。

## 2026-12-26 16:16（UTC+08:00）｜C02c 第一小步：本机图像与保存恢复核心（待隔离编译）
- C02a 已由 QA 独立 21/21 复验通过（289303a，08:04:05 UTC）。按 PM 获批范围继续 M1 C02c，不接真实 Camera/Chat/网络/MediaStore/API/设备。
- 本机 Provider：统一 context.noBackupFilesDir/photo_tasks/v1/owner.id（稳定原子持久，身份缺失且有数据或损坏时拒绝，不随登录/Intent 重建）；records/artifacts 子根，前端按 Found/Rejected 和 store.resolve 显式 extra 协议消费。
- 私有图像与执行器：版本 artifact 保存 opaque ID、实际字节数、SHA256、宽高/媒体类型；同任务文件原子 write-once，实际本地字节读回+注入 probe 校验，不把2560预览等同全图；原片/候选父链与 scope CAS，local tool whitelist 前置并再次核验，未知/远端工具整体拒绝，不调用旧 Agent 云 commit。图像可读不证明保护区正确，需人工复核；版本失败保持上一可用版本，stale 结果不登记。
- 稳定保存：Record 内部格式 v2（读v1兼容、无artifact的旧记录不允许真实executor保存；G01 wire仍1）；已批准action先持久claim再Gallery prepare、已有URI先持久化后写；finalized且实际读回匹配字节/哈希/宽高/可读探针才成功，并持久真实URI与回执；未知分配/写/回执未证实不自动重放，恢复只查询精确URI或action绑定、不再次allocate/write。明确未创建或确认不存在才回待确认，保留原图，需新approval/action。
- **本地回滚点：** dot/m1-local-photo-task HEAD **4e258e728a77eb952fd6bd9eee271f4b1f21e85a**（commit message explicitly pending isolated validation），精确11个agent/task主/测试文件，diff --cached --check通过、index空。前端安全checkpoint四文件（CameraScreen.kt、LocalTaskUi.kt、LocalTaskUiBoundary.kt、LocalTaskUiBoundaryTest.kt）保持dirty并未纳入；未触正式树源码。新增 Provider 3 + Executor 11 fake用例；**尚未执行编译或测试**，不宣称新增通过数量。登录用户手测优先，PM选择先本地回滚点，集成从此SHA建clean独立验证树，待缓存空闲后离线JVM复验，避免前端未完成checkpoint影响验证。
- **剩余风险/交接：** 实际MediaStore适配器/readback、真实图像decode/保护区/相机/聊天历史/ASR/队列接线待后续单项；分配URI到记录持久化之间仍可能崩溃，claimed无URI只查action或待用户核实，不盲目补传/重复保存。版本落盘后CAS失败可能留未引用私有文件，未实现自动清理以防损伤原图；仅验证合成文件而非真机。App-private owner不代表真实认证用户。未真实调用模型、设备、网络，未合并、推送。

## 2026-12-26 16:20（UTC+08:00）｜已选图含混隐私预检补漏（待独立编译）
- 架构静态补查指出“这张图别传”“keep this photo local”及用户已选图、短隐私否定可能未拦截。PM批准纯 parser 小步。C02c fixed 4e258e7 detached QA 树已核实建立，不受本次编辑影响。
- M1 原独立分支新增本地回滚点 **41b1074ac9fd1e32f1d58b7fb7fa5254331ba878**（父4e258e7，commit明确 pending validation）。精确只改 LocalTaskIntentParser.kt / LocalTaskIntentParserTest.kt 两文件。新增可选 named selectedImagePresent 默认false；短词边界、同义/英文 local、已选图+隐私含混先本机 Draft/Clarify，普通无隐私选图编辑如“调亮一点”“别发黄”保持原NormalChat；“只留在手机”仍为目的地，不能自动视为用户断言禁网，未授权网络仍默认本机。
- 新增两组纯JVM回归（短限制、英文、已选图正控及显式本机目的地），**尚未编译/运行**。diff --cached --check通过、index空；前端4个dirty安全checkpoint未纳入，未触 detached QA 工作树。登录编译优先，QA先验证4e258e7 core，随后另以本SHA验证；不把历史21项或预期37项当新增通过。
- 仍是有限词表，不承诺理解所有自由文本；实际前端必须在历史/任何联网前调用preflight及显式本机入口，未与真实Chat/Camera处接线。已向前端同步新named参数，禁止真实模型/手机/网络、合并与推送。

## 2026-12-26 16:41（UTC+08:00）：C02c 实际本地适配器（源码已编译，尚未真机）
- QA 独立复验：41b1074 冷编译 37/37 通过（Provider3、Executor11、Parser7、Codec5、Policy7、Store4）；前端 C02b de83df1 独立 18/18 通过。本轮基于 de83df1，不合并G01/正式工作树。
- Android 实现：统一 AndroidLocalTaskRuntime 复用 app-private owner/store，ImageDecoder 全尺寸实际解码、拒绝 partial/animated、64MiB/24MP decode 与16MP处理上限、无降采样。确定性受限曝光、轻降噪、锐化、warm/neutral/film 色调滤镜；仅8-bit opaque sRGB，已知 HDR/多图/动态照片/宽色域不扁平化，其他工具明确拒绝。原图字节不变；候选全显示尺寸 PNG；不读EXIF GPS属性。保护区无可靠mask核验则保留已验证选中版本，Preserved（protected_source_kept），无变更不造新候选（no_local_pixel_change）。
- Gallery：Android Q+ scoped external_primary 单一自有 Images row，用完整 owner/task/revision/version/action/approval/artifact 哈希绑定确定性名称、Pictures/NegativeSpace/、ownerPackageName/MIME/准确ID；先持久 claim 再 allocate，持久 pending URI 后再次校验原始artifact digest与owner/pending再写，finalized+精确读回/EOF/字节哈希/真实尺寸可读才持久保存回执；未知查不到或权限/写入异常不自动重放，不删用户照片，不走旧云commit。API28明确不可相册保存。不把历史duplicate当现在仍可打开。v1只读兼容，无artifact/无已持久URI或URI不一致禁止新SAVED。
- **本地提交：4c8d5016809de9513b221b31754ac68f0c1aef6f**（dot/m1-local-photo-task；父de83df1）。明确15个 agent/task 与对应JVM测试文件（+677/-25）；git diff --cached --check通过、index/仓库clean、未修改正式源码/Plan、无merge/push。
- **自测证据：** 本机已缓存 Gradle --offline :app:testDebugUnitTest --tests 'com.example.mpfor200.agent.task.*Test'，最终 BUILD SUCCESSFUL 10s，8类XML UTC 08:40:34–35，50/50 全过（Provider3/GalleryTarget6/Pixel5/Executor13/Parser7/Codec5/Policy7/Store4），0失败、0跳过、0错误。真实Android类编译，纯JVM合成像素/fake saver/存储和精确URI/owner/hash边界测试。未运行真实ContentResolver/Android decoder、没有设备/照片/网络/模型请求。待QA固定SHA独立复验。
- **未覆盖与风险：** OEM媒体库对owner列/selection、pending可见性、权限、同步、实际JPEG/EXIF方向/损坏/宽色域及相册读回均须用户批准真机合成测试；系统相册备份非应用可控。尺寸/像素超限不降画质；任务保护不冒充区域分割；未实现自动白平衡、CLAHE、auto_filter_local等工具，明确拒绝。C02b UI仍待真正调用runtime；C02c CameraScreen拍摄入口/预览/回退/手动保存/恢复及J01零外发全链路尚未验收。后续PM批准 C02b 精确旧摄影预设回退与单CAS reviseWithHistory 小修，先独立验证当前提交，不影响用户登录手测。

## 2026-12-26 16:47（UTC+08:00）：C02b 单CAS修订；精确旧预设联调待验证
- 独立 QA 对 4c8d501：50/50 JVM 与54/54额外纯gate probe（network callbacks=0）通过；设备 MediaStore/decoder 仍未实测。QA发现同owner不同 task 可由人工传同 approvalId（记录约束仅task内），当前不是实际重写/泄漏，target label含task ID。PM明确后续实际UI每次用户确认新随机actionId/approvalId，绑定当前owner/task/revision/version，禁止复用或扩大生产全局去重。
- C02b 修订原先两次CAS可能出现新任务卡已持久但历史未写的半提交。**本地提交 cc5acf3f89bb8f6ed0b56442490d285b90fc4944**（父4c8d501）只改 PhotoTaskRecord.kt 与 PhotoTaskStoreTest.kt（+58/-2），向后兼容。reviseWithHistory 同一 immutable next+store CAS完成 rev+1、generation+1、清旧执行/审批、保存私有history；非法raw/stale/write失败/claimed均拒绝，旧完整bytes及scope/history保留。
- 自测：Gradle缓存串行 --offline，BUILD SUCCESSFUL 10s，52/52、8类XML UTC 08:46:27–28Z，无fail/skip/error，新增2项store回归、精确stage/commit后clean。
- LegacyPreset 新sealed结果及3个纯回归已在原M1的 LocalTaskIntentParser.kt/Test.kt 落盘，未stage，待前端三文件联调恢复exhaustive when与真正UI的单CAS调用。隐私/强制本机/active/已选图/歧义/硬保护/云意图优先，只有无约束短句使用旧精确摄影预设pure callback；异常Clarify，复杂任务仍Draft/Clarify。联合测试完成由集成唯一显式stage/commit，本岗不抢index，不将未编译内容声称通过。
- 状态：未调用真实模型、设备、外网、生产API/DB，也未merge/push；真实拍摄/相册J01闭环仍需PM分派后续A/B/C段及真机测试。

### 16:48（UTC+08:00）联合初验与CAS失败语义校准
- 初步联合源（2 Agent + 3 UI），offline 16s BUILD SUCCESSFUL，68/68（Agent55 + LocalTaskUiBoundary8 + DotIntent3 + AppShortcut2；11 XML 08:48:05–06Z，0失败/错误/跳过）；此证据仅初验，不视为最终联调验收。QA缓存已释放，先独立核cc5acf3，前端补明确读取/恢复状态后需完整重跑。
- 精确校准 cc5 的失败证明：fake writer 在落盘前抛错时，测试证明旧记录完整不变；若原子 move 已发生而调用随后抛错，持久状态可能已是完整新revision+history（不是半提交）。UI必须把未知结果当阻断、仅显式重读对账：确认完整旧scope或完整新revision，不能报告“必为旧状态”、自动再写或退回远端。待前端后续补丁、重新编译与集成唯一显式commit。

- PM明确后续C段风险处理：Q+ MediaStore空查询、权限过滤、pending未finalize或readback不确证，一律claimed Unknown，仅只读对账，禁止自动取消/重复写/重试/修改revision；可显式退出页面，保留私有record与待核验URI。允许用户主动放弃未知旧动作并可能新写重复照片，须另行产品/用户决策，不在本轮实现。已同步架构J01风险。

- QA固定cc5acf3独立复验：52/52 + 额外22/22 CAS probe通过。已实证fake writer完成atomic move再throw时，调用返回Rejected，但读盘得到完整revision2+history一次，old scope拒绝后续更新、实际writes=1；支持UI新增未知态只读核验。等待前端最终联动后整套重跑。

## 2026-12-26 16:53（UTC+08:00）：C02b 精确旧入口与原子修订未知态最终联调
- **本地联合提交 82decc0ac39c36cb8a9d2fbe83dafefc520506aa**（父cc5acf3；集成唯一精确stage/commit，Agent 2与前端4文件，共+369/-32，逐文件原始SHA256与staged diff已核一致，clean/index空，未merge/push）。本岗两文件 LocalTaskIntentParser.kt/Test.kt 的 LegacyPreset 明确纯callback不走泛化聊天：active/force/selected/隐私/歧义/硬保护/云意图都先拦；只有旧整句精确预设走原本地拍摄卡，复杂任务保Draft/Clarify，匹配异常不联网。
- 前端联合：旧任务修订一次CAS；写异常冻结输入和任务动作，不声称旧值一定保留。对同一ID显式重读并完整 canonical 比较before/intended：完整旧值允许用户手动再提交，完整新值须用户复核再读同一记录才清已提交输入；读坏/不同history/其他未知态保持阻断。不自动重写、退旧云或执行。
- **最终冻结6文件编译及纯测试：** cached Gradle --offline 12s BUILD SUCCESSFUL，70/70（Agent55/UI Boundary10/DotIntent3/AppShortcut2；11 XML UTC08:52:19–20Z；0 fail/error/skip），初验68不作为最终结果。新增测试覆盖短预设精确路线、隐私/已选图/active/force等不访问旧matcher、异常Clarify、after-atomic-move未知和异记录/坏读阻断。当前等QA固定82decc0独立70项复验。
- 无设备/真实模型/网络/生产API数据库操作；真实独立CameraX、实际Gallery Android readback、J01任务内出站拦截仍需按PM授权分阶段A状态分流与中断恢复、B本机拍摄和私有读写、C显式保存与只读对账。此commit不包含A/B/C新功能，也不影响用户当前登录手测包；未改正式源码、Plan或他人报告。

## 2026-12-26 16:58（UTC+08:00）：隐私有限语法补漏与后续A段范围
- 独立QA固定82decc0：70/70 + 41/41额外纯探针。纯route实证选图7例“别传吧/别发吧/这张图别传吧/别发图/不要发图/不许发图/招牌上的字别变”原返回Legacy(chat=false)，未实际联网/上传。PM独立批准两文件小修，优先于A段。
- **本地提交 4e735c6815255d3222f2e4b2bbabba32e0127206**（父82decc0；2文件 LocalTaskIntentParser.kt/Test.kt +56/-6；diff --cached --check通过、clean/index空）。有限否定语法+可选再/先/自动/直接等修饰+把/将/图片对象+明确发送动词/裸传发边界（终止、标点、吧呢啦哈哦啊等语气词、单字图、对象/方向）；选图下已知硬保护或明确元素+保护约束只本机Draft/Clarify；“不连网”等禁网词补足。普通色彩编辑仅剔除完整颜色词对泛隐私词的误触，所有真实否定传输检测仍用原文。
- 自测最终完整offline 10s BUILD SUCCESSFUL，73/73（Agent58含Parser13、UI Boundary10、DotIntent3、AppShortcut2；11XML UTC08:57:55–56Z，0fail/error/skip）。新增3组含QA七例、对象前置/副词/单字图/语气词、复合“别发黄也别发图”、硬保护选图与无图“字别变”区别、普通“别发黄/白/紫”“照片别发白”“如果允许调暖一点”、明确旧preset正控。待QA固定本SHA实际route独立复验；不是任意自然语言全面安全证明，仍保守显式本机入口。
- **A段设计（PM已认可，尚未写源码，待本次隐私QA+静审通过后开工）：** Agent新增 LocalTaskResumeState.kt 与对应JVM测试，仅纯分类 Draft/Ready/Interrupted(选中artifact元数据有无)/Review(artifact元数据、未claim审批)/SaveRecovery(claimed、known URI有无)/SavedHistory(历史回执)/Cancelled；用户显式中断PROCESSING时同scope CAS failProcessing，有选中版本保留回AWAIT_CONFIRM、无选中回READY，失败/未知锁操作仅显式重读，迟到旧scope失效。分类不读文件、不写盘、不自动恢复或执行；中断只操作私有record，不读图/相册/真实adapter。
- A段前端白名单：CameraScreen.kt仅CameraActivity explicit本机入口、AiEditScreen.kt、LocalTaskUiBoundary.kt、LocalTaskUi.kt、LocalTaskUiBoundaryTest.kt。只有无task extra走旧相机，合法strict不同phase留本机，DRAFT/CANCELLED/坏ID拒绝；READY仍待B，Review元数据不宣称实际可读、未领取批准需未来用户核对，claimed只待C只读对账，Saved历史不证明相册现在存在。任务卡仅显式重读同ID/scope后打开READY/PROCESSING/AWAIT_CONFIRM/SAVED的本机状态页，恢复状态先用户复核。测试全phase、v1无artifact、有/无pendingURI、unclaimed、历史回执、错误ID/owner/stale scope、一次显式中断/前后落盘异常、无旧路由/权限/网络回调。Agent core独立编译+commit，前端再接线独立编译+commit、独立QA；B CameraX、C实际保存/相册权限及设备均不在A。禁止模型/网络、设备、merge/push。

## 2026-12-26 20:00（UTC+08:00）：v4.4.1 稳定候选 Agent/C01 只读验收
- 候选源码基线 **6b53d982a3517c68c8815efbf8d8b3dca68b6607**，Android 2.4.1/code16。实查 AgentOrchestrator.kt、SaveOnlyCompletion.kt/对应单测、CameraScreen.kt、CameraSaveFeedback.kt/对应单测与此前稳定验证点 **5b9dfe9** 内容一致；SaveOnlyCompletion.kt 与单测的 blob 亦精确匹配 **5edd9b7**。相较 v4.4 基线 aba802b，Agent 源码/测试仅上述 Orchestrator、SaveOnlyCompletion、SaveOnlyCompletionTest 三文件变更。G01 d52741d、M1 82decc0/4e735c6 不是候选祖先；候选树未含 agent/task、本机任务界面或 photo_task 契约，不发布尚未验收的 M1/G01。
- Save Only：SaveOnlyCompletion.kt 17–46，保存回调 null/blank/非取消异常均标记 save_gallery FAILED，savedUri=null、savedOnly=false、AWAITING_CONFIRM、保留预览与既有 checkpoint；不发送 saved 审计、不删除 checkpoint、不自动重试；取消向上传播。有效非空 URI 才走 DONE、清 checkpoint 与 saved 审计。CameraSaveFeedback.kt 根据实际 save 状态及本轮精修/超分状态提示成功、降级或未确认；CameraScreen.kt 2104–2166、2471–2492 的显式重试确认绑定当前 run、失败 step 与保存/发布目的，明确重新精修可能消耗额度/产生费用，已取消/被替换的 job 不可显示成功或刷新新会话。
- 回退保留原有 step rollback/rerun：AgentOrchestrator.kt 323–491，读取原图或缓存快照恢复当前画面，后序步骤标记已回滚或重新执行；这是流程/缓存回退，不负责撤销已发生的云请求、写入或发布；未验证真机效果。
- 边界：仅保存不发布 **并非本机隐私模式**。AgentOrchestrator.kt 527–559 在用户确认后仍可上传原图、调用即梦并下载成品，按选择执行云端超分；失败保留已有处理结果。最终缓存预览最大边2560，不代表全分辨率相册成品。现有相册 saver 只以非空 URI/写入回调为成功依据，没有像 M1 的真实读回、内容哈希/解码验证；实际相册权限、OEM行为、写入成功与画质仍由真机验证，不能以本次静态审查冒充。SaveOnlyCompletionTest 包括 null、blank、异常、成功及取消五种 fake saver 测试，CameraSaveFeedbackTest 覆盖本轮降级/完成与旧job guard；本轮仅核对既有测试内容，未另运行 Gradle。
- 本岗只读核候选源码、提交树与祖先/差异，未调用生产模型、手机、外网或构建，未改正式源码/Plan，未 stage、commit、merge、push。仅追加本报告；候选发布由 PM 与集成岗按用户授权及整体验收结论办理。后续 M1 隐私新反例修订留在独立开发分支。
