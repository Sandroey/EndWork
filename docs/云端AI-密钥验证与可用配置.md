# 云端 AI 密钥验证与可用配置

> 验证时间：2026-11-17 11:40–11:50（Asia/Shanghai）
> 验证方式：直接打官方端点 + 通过本地后端接口调用，两轮都记了延迟与 token。

## 一、结论

两把 Key **都能用**，而且都已接进后端（`/api/ai/caption`、`/api/ai/plan`、`/api/ai/chat` 三个接口实测返回 `provider: "remote"`）。

| 项目 | 端点 / 模型 | 结果 | 延迟 |
|---|---|---|---|
| DeepSeek 文本 | `deepseek-flash` | ✅ HTTP 200 | 0.6–1.1s |
| DeepSeek 看图 | `deepseek-flash` + `image_url` | ✅ HTTP 200，能读出画面内容 | 1.6–2.4s |
| DeepSeek JSON 输出 | `response_format=json_object` | ✅ 能稳定产出可解析 JSON | 1.6–2.0s |
| 方舟 Agent Plan 出图 | `/api/plan/v3/images/generations` + `doubao-seedream-5.0-pro` | ✅ HTTP 200，返回可用 URL | 17–35s / 张 |
| 剪影 → 透明 PNG | 白底黑剪影 + 亮度抠图 | ✅ 可直接做姿势叠层 | 本地 <100ms |

## 二、三个坑（不踩会浪费半天）

### 1. 方舟有两套 Key，打错端点会 401

```
Agent Plan Key  → https://ark.cn-beijing.volces.com/api/plan/v3/...   200
同一个 Key       → https://ark.cn-beijing.volces.com/api/v3/...       401 AuthenticationError
```

`401` 在这里**不代表 Key 写错了**，而是"这把 Key 没有按量付费权益"。反过来说，按量付费的 Key 打 `/api/plan/v3` 也会报同样的错——所以报错信息长得一样，得先确认套餐归属。

另外：模型名必须是 **`doubao-seedream-5.0-pro`**（返回里会规范化成 `doubao-seedream-5-0-pro`）。
以下名字在这个套餐里会返回 `404 UnsupportedModel`：`doubao-seedream-5.0-lite`、`doubao-seedream-5.0`、`doubao-seedream-4-0-*`、`seedream-5.5`。

### 2. DeepSeek 默认会"先思考再回答"，正文直接是空串

`deepseek-flash` 是推理型模型，不关思考时：`finish_reason=length`、`content=""`、`reasoning_tokens` 把 max_tokens 吃光。

实测四种写法的效果：

| 写法 | 结果 |
|---|---|
| 不传任何参数 | ❌ 400 token 全花在推理上，正文为空 |
| `reasoning_effort: "minimal"` | ⚠️ 仍会思考（851 推理 token），3.7s |
| **`reasoning_effort: "none"`** | ✅ 1.8s，直出 JSON |
| **`thinking: {"type": "disabled"}`** | ✅ 1.9s，直出 JSON |

### 3. Seedream 出的是 JPEG，没有透明通道；也不支持一次多张

- 请求里写"透明背景"也仍返回 **JPEG / RGB**（1024×1024，约 80KB），alpha 需要自己做。
- `sequential_image_generation: "auto"` 在该模型上返回 `400 InvalidParameter`（不支持）。
- 单张耗时 17–35s：**只能当"准备期生产工具"，不能进运行时链路**。

## 三、已验证的落地配置

写进 `backend/.env`（该文件已在 `.gitignore` 里，不要提交）：

```ini
LLM_BASE_URL=https://api.deepseek.com
LLM_API_KEY=<DEEPSEEK_KEY>
LLM_CHAT_MODEL=deepseek-flash
LLM_VISION_MODEL=deepseek-flash
LLM_TIMEOUT=30
LLM_DISABLE_REASONING=true        # 新增：统一关掉思维链

ARK_AGENT_PLAN_BASE_URL=https://ark.cn-beijing.volces.com/api/plan/v3
ARK_AGENT_PLAN_KEY=<ARK_AGENT_PLAN_KEY>
ARK_IMAGE_MODEL=doubao-seedream-5.0-pro
```

配套代码改动（已提交到工作区）：

- `app/config.py`：新增 `LLM_DISABLE_REASONING`
- `app/services/llm.py`：`_post_chat` 里对 `deepseek*` 模型自动注入 `reasoning_effort: "none"`
  —— 单一收口，文案/规划/对话三个调用点都受益，不用各自记得传

## 四、后端接口实测

| 接口 | 实测结果 | 延迟 |
|---|---|---|
| `POST /api/ai/caption` | 3 条候选文案，`provider=remote`（"青海湖的风把云吹得很薄。…"） | 1.04s |
| `POST /api/ai/plan` | 6 步计划 + 中文理由，先降噪后锐化、超分置末 | 1.92s |
| `POST /api/ai/chat` | 摄影问答正常，`provider=remote` | 1.87s |
| `pytest tests` | **46 项全通过**（测试里强制 `LLM_ENABLED=false`，断网路径不受影响） | 3.5s |

## 五、姿势模板生产流程（已跑通）

```
Seedream(doubao-seedream-5.0-pro)
   prompt: 纯黑剪影、纯白背景、无文字、全身、正面平视、极简
        ↓  1024×1024 JPEG（17–35s，约 ¥0.1–0.3/张，以账单为准）
   亮度抠图：alpha = ((255 - luma) / 255) ^ 0.75
        ↓
   白色 RGBA 素材（叠层用，可再染成品牌青）
```

证据：`docs/images/studio/05-pose-template-raw.png`（白底原图）、`05-pose-template-alpha.png`（抠图后叠在中灰背景上，透明生效）。

12 张模板的一次性成本：约 4–10 分钟、几块钱；之后永久复用，答辩现场不依赖生图 API。

## 六、延迟预算（决定哪些能实时）

| 场景 | 端上 | 云端 | 建议 |
|---|---|---|---|
| 构图框/网格/水平 | 5–8ms | — | 纯端上，12fps 无压力 |
| 姿势关键点 | 15–25ms | — | 端上 MediaPipe，云端做不了 |
| 教练话术（"往右半步"） | 模板兜底 | 1.8s | 只发**结构化数字**，3–5s 一次 |
| 美学评分 | 即时启发式 | 1.6–2.4s | 端上先给分，云端异步校准 |
| 风格推荐 | 规则映射 | 1.8s | 跟评分同一次请求带回 |
| 姿势模板生成 | — | 17–35s | **只在准备期跑** |

## 七、安全提醒

- 两把 Key 都在对话里出现过（等于已暴露）。**项目结束后请到控制台轮换一次**。
- 代码里不要出现明文 Key：后端从 `.env` 读，客户端不碰云端 Key。
- 自检脚本 `backend/tools/probe_ai_keys.py` 只从环境变量读，可安全提交：

```powershell
$env:DEEPSEEK_API_KEY="sk-..."
$env:ARK_AGENT_PLAN_API_KEY="ark-..."
cd project/backend
python tools/probe_ai_keys.py          # 全量（含出图，约 30s）
python tools/probe_ai_keys.py --skip-image   # 只测文本+看图，省钱
```

## 八、下一步（P3 待做）

1. 新增 `POST /api/ai/coach`：纯结构化特征 → DeepSeek → `{tips, style, confidence}`，2s 超时、失败退本地模板
2. 新增 `POST /api/ai/aesthetic`：720px 缩略图 + 特征 → 评分校准，3–5s 节流 + dHash 缓存
3. 相机侧接入：`ImageAnalysis` → 端上特征 → 调 coach → 叠加层/TTS
4. 用 Seedream 批量生成 8–12 张姿势模板，抠图后放 `backend/static/pose_templates/`

预估：1 与 2 合计 2–3 天；3 需要 MediaPipe 依赖与一次联网构建。

---

## 九、P3 已落地（2026-11-17）

### 1. 两个新接口

| 接口 | 入参 | 出参 | 实测 |
|---|---|---|---|
| `POST /api/ai/coach` | 结构化特征（主体位置/倾角/五条规则分/分数）+ mode + pose_deltas | `tips[]` `style` `confidence` `provider` `cached` | 1.1–1.2s，`remote` |
| `POST /api/ai/aesthetic` | 720px 图片 URL + 同样的特征 | `score` `tips[]` `style` | 1.2s；重复调用命中缓存 0.02s |

真机前的实测样例（DeepSeek 返回）：
```
coach(构图) → ["逆时针微调手机，让地平线回正",
               "右移镜头，把主体放到三分线交点",
               "靠近主体，减少空旷留白"]   style=城市三分构图  1.16s
coach(姿势) → ["左臂抬高约26度", "右肘放低约15度"]        1.10s
aesthetic   → score=62, ["屏幕反光严重，画面偏灰暗", ...]  1.22s
```

### 2. 三条工程约束

- **超时 2.6s**：相机等不起；超时立刻回落到本地阈值话术，`provider=local`，界面不需要区分也能用。
- **两档节流**（客户端 `CoachDispatcher`）：画面没变 2.5s 一次，画面变了 0.6s 就能问一次；特征先量化（位置 5%、倾角 0.5°、分数 5 分），量化后一样就不发请求。
- **不写 `ai_process_records`**：相机每 3 秒一次会把记录表刷成噪音；记录只保留给真正产出成品的操作。

### 3. 测试

| 位置 | 数量 | 覆盖 |
|---|---|---|
| `backend/tests/test_coach.py` | 7 | 断网回退、乱输入不 500、姿态角度→中文、缓存命中、鉴权、无图回退、极端输入不空 |
| `app/src/test/.../CoachDispatcherTest.kt` | 5 | 节流、量化去重、变化即请求、断网兜底、姿态话术 |

合计：后端 **53 项**、客户端 **20 项**，全绿。

### 4. 下一步

相机侧接线（`ImageAnalysis` → 特征 → `CoachDispatcher` → 叠加层 + TTS），以及用 Seedream 批量出 8–12 张姿势模板。
