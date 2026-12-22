"""多 agent 编排的测试。

重点不是"模型答得对不对"（那部分靠实测），而是**工程约束**：
    · 云端框与端上框不一致时必须回退端上（防跳框）
    · 云端给非法 crop（超范围、非方形、像素坐标）必须被拒
    · 模型不可用时接口仍要返回可用结果（断网/没配 Key）
    · 姿态角度的阈值与文案
"""
from __future__ import annotations

import pytest

from app.agents import coordinator
from app.agents.base import iou, merge_framing, normalize_crop


# ==================== 纯几何 ====================

def test_normalize_crop_accepts_square_and_clamps():
    assert normalize_crop([0.2, 0.3, 0.6, 0.6]) == (0.2, 0.3, 0.6)
    # 按原始中心和较长边等比扩展，不能切掉原始矩形中的主体。
    l, t, side = normalize_crop([0.2, 0.1, 0.5, 0.7])
    assert (l, t, side) == pytest.approx((0.1, 0.1, 0.7))
    assert normalize_crop([0, 0, 1, 1]) == (0, 0, 1)
    # 越界被拉回
    l, t, side = normalize_crop([0.9, 0.9, 0.6, 0.6])
    assert l + side <= 1.0 + 1e-6 and t + side <= 1.0 + 1e-6
    # 过小被抬到下限
    _, _, side = normalize_crop([0.1, 0.1, 0.05, 0.05])
    assert side >= 0.34


def test_normalize_crop_handles_percent_and_garbage():
    # 像素/百分比风格：0~100
    l, t, side = normalize_crop([20, 30, 60, 60])
    assert abs(side - 0.6) < 1e-6 and abs(l - 0.2) < 1e-6
    assert normalize_crop(None) is None
    assert normalize_crop([1, 2, 3]) is None
    assert normalize_crop(["a", "b", "c", "d"]) is None


@pytest.mark.parametrize("bad", [
    [float("nan"), 0.1, 0.5, 0.5], [0, 0, float("inf"), 0.4],
    [0.1, 0.1, -0.5, 0.6], [0, 0, 0.7, 0], [0, 0, 640, 480],
    [True, 0, 0.6, 0.6], [0, 0, 0.3, 60],
])
def test_invalid_geometry_is_not_actionable(bad):
    assert normalize_crop(bad) is None


def test_iou_bounds():
    a = (0.1, 0.1, 0.5)
    assert iou(a, a) == pytest.approx(1.0)
    assert iou(a, (0.8, 0.8, 0.1)) == 0.0
    assert 0.0 < iou(a, (0.3, 0.3, 0.5)) < 1.0


def test_merge_prefers_client_when_cloud_disagrees():
    client = (0.1, 0.1, 0.5)
    far = (0.6, 0.6, 0.35)          # IoU 很低
    chosen, source = merge_framing(client, far)
    assert chosen == client
    assert source == "client-rejected-cloud"


def test_merge_accepts_cloud_when_close():
    client = (0.2, 0.2, 0.5)
    close = (0.24, 0.22, 0.5)
    chosen, source = merge_framing(client, close)
    assert chosen == close
    assert source == "merged"


def test_merge_without_client_uses_cloud_and_vice_versa():
    assert merge_framing(None, (0.3, 0.3, 0.4))[1] == "cloud"
    assert merge_framing((0.3, 0.3, 0.4), None)[1] == "client"
    assert merge_framing(None, None) == (None, "none")


# ==================== 编排（模型关闭） ====================

def _features(**over):
    base = {"subject_x": 0.3, "subject_y": 0.4, "tilt_degrees": 2.0, "score": 66,
            "rules": {"thirds": 55, "level": 70}}
    base.update(over)
    return base


def test_compose_falls_back_to_client_crop_without_model():
    result = coordinator.compose(
        image_b64="",
        features=_features(),
        client_crop=[0.2, 0.25, 0.6],
    )
    assert result["framing"] is not None
    assert result["framing"]["source"] == "client"
    assert abs(result["framing"]["zoom"] - round(1 / 0.6, 1)) < 0.05
    # 每个 agent 都要在返回里交代自己做了什么
    names = {a["agent"] for a in result["agents"]}
    assert {"framing", "stylist"} <= names
    assert result["provider"] in ("local", "remote")


def test_rejected_cloud_does_not_leak_its_directions(monkeypatch):
    from app.agents.base import AgentOutcome

    def fake(*args, **kwargs):
        return AgentOutcome("framing", True, {"crop": [0.6, 0.6, 0.4, 0.4], "reason": "向右移动"})

    monkeypatch.setattr(coordinator.framing_agent, "run", fake)
    result = coordinator.compose("", _features(), client_crop=[0.05, 0.05, 0.5])
    assert result["framing"]["source"] == "client-rejected-cloud"
    assert not result["tips"]


def test_bad_agent_does_not_break_local_fallback(monkeypatch):
    def broken(*args, **kwargs):
        raise RuntimeError("bad model response")

    monkeypatch.setattr(coordinator.framing_agent, "run", broken)
    result = coordinator.compose("", _features(), client_crop=[0.1, 0.2, 0.6], prefer="cloud")
    assert result["framing"]["source"] == "client-fallback"
    assert result["framing"]["crop"] == [0.1, 0.2, 0.6, 0.6]
    assert result["style"]


def test_framing_uses_vision_model_and_rejects_bad_json_shapes(monkeypatch):
    from app.agents import framing

    calls = []

    def reply(*args, **kwargs):
        calls.append(kwargs["model"])
        return "[]"

    monkeypatch.setattr(framing.llm, "is_available", lambda: True)
    monkeypatch.setattr(framing.llm, "LLM_VISION_MODEL", "test-vision")
    monkeypatch.setattr(framing.llm, "chat_json", reply)
    assert not framing.run("test").ok
    assert calls == ["test-vision"]


def test_compose_returns_style_even_when_model_off():
    result = coordinator.compose("", _features(), scene="夜景")
    assert result["style"], "断网时也要有风格标签"
    assert result["framing"] is None or result["framing"]["source"] in ("client", "cloud")


@pytest.mark.parametrize("prefer", ["balanced", "cloud"])
def test_full_frame_or_missing_verdict_still_crops_preview(monkeypatch, prefer):
    from app.agents.base import AgentOutcome

    missing = coordinator.compose("test-image", _features(), prefer=prefer)["framing"]
    assert missing["zoom"] >= 1.1
    assert missing["source"] == "local"
    monkeypatch.setattr(coordinator.framing_agent, "run", lambda *a, **k: AgentOutcome(
        "framing", True, {"crop": [0, 0, 1, 1], "reason": "保持原图"}
    ))
    result = coordinator.compose("test-image", _features(), prefer=prefer)
    left, top, side, height = result["framing"]["crop"]
    assert side == height and side <= 1 / 1.1
    assert left + side / 2 == pytest.approx(0.5)
    assert top + side / 2 == pytest.approx(0.5)
    assert "保持原图" not in result["tips"]


@pytest.mark.parametrize(("name", "x", "valid"), [
    ("自然偏重心", 0.33, True), ("虚构动作", 0.5, False), ("自然偏重心", 1.2, False),
])
def test_pose_must_come_from_preview_shortlist(client, auth_headers, monkeypatch, name, x, valid):
    import json
    from app.agents import framing

    def reply(messages, **kwargs):
        if isinstance(messages[-1]["content"], str):
            return '{"style":"清新"}'
        assert "自然偏重心" in messages[-1]["content"][0]["text"]
        return json.dumps({"crop": [0.1, 0.1, 0.8, 0.8], "pose": {"name": name, "x": x}})

    monkeypatch.setattr(framing.llm, "is_available", lambda: True)
    monkeypatch.setattr(framing.llm, "chat_json", reply)
    response = client.post("/api/agent/compose", headers=auth_headers, json={
        "mode": "both", "scene": "人像", "pose_options": ["自然偏重心", "背手远望"], "image_b64": "test",
    })
    assert response.status_code == 200
    assert response.json()["framing"]["source"] == "cloud"
    assert response.json()["pose"] == ({"name": name, "x": x, "ground": None} if valid else None)


@pytest.mark.parametrize("surface", ["wall", "water", "table", "chair", "unknown", None])
def test_empty_scene_cannot_place_people_on_non_ground(surface):
    from app.agents.framing import _standing_area
    area = {"surface": surface, "zone": [0.2, 0.68, 0.8, 0.92], "clear": True, "height": 0.6}
    assert _standing_area(area) is None
    area["surface"] = "path"
    assert _standing_area(area)["zone"] == area["zone"]
    assert _standing_area({**area, "clear": False}) is None
    assert _standing_area({**area, "zone": [0.04, 0.12, 0.8, 0.46]}) is None
    assert _standing_area({**area, "zone": [0.2, 0.62, 0.25, 0.99]}) is None
    assert _standing_area({**area, "height": float("nan")}) is None


def test_portrait_only_uses_one_vision_call_and_returns_no_crop(client, auth_headers, monkeypatch):
    import json
    from app.agents import framing

    calls = []
    site = dict(surface="path", zone=[0.24, 0.68, 0.78, 0.96], feet_y=0.85, height=0.68,
                clear=True, reachable=True)

    def reply(messages, **kwargs):
        calls.append(messages)
        return json.dumps(dict(name="自然偏重心", x=0.41, ground=site, crop=[0.1, 0.1, 0.8, 0.8]))

    monkeypatch.setattr(framing.llm, "is_available", lambda: True)
    monkeypatch.setattr(framing.llm, "chat_json", reply)
    body = dict(mode="portrait", image_b64="test", pose_options=["自然偏重心"], client_crop=[0, 0, 0.5])
    answer = client.post("/api/agent/compose", headers=auth_headers, json=body).json()
    assert len(calls) == 1 and "crop" not in str(calls)
    assert answer["framing"] is None and not answer["style"]
    assert answer["pose"]["ground"]["feet_y"] == 0.85
    assert [a["agent"] for a in answer["agents"]] == ["portrait"]
    body["subject_hint"] = [0.4, 0.46]
    people = coordinator.compose(**body)
    assert len(calls) == 2 and people["pose"].get("ground") is None


@pytest.mark.parametrize("change", [
    dict(surface="water"), dict(surface="wall"), dict(surface="table"), dict(reachable=False),
    dict(clear=False), dict(feet_y=0.61), dict(height=0.85), dict(zone=[0.55, 0.71, 0.94, 0.96]),
])
def test_portrait_rejects_blocked_or_inconsistent_feet_but_keeps_the_action(monkeypatch, change):
    from app.agents import framing

    site = dict(surface="grass", zone=[0.16, 0.68, 0.88, 0.94], height=0.65, feet_y=0.82,
                clear=True, reachable=True)
    monkeypatch.setattr(framing.llm, "is_available", lambda: True)
    monkeypatch.setattr(framing, "_vision", lambda *args: dict(name="转肩回看", x=0.4, ground={**site, **change}))
    result = coordinator.compose("test", mode="portrait", pose_options=["转肩回看"])
    assert result["pose"] == {"name": "转肩回看", "x": 0.4}
    assert result["framing"] is None


def test_portrait_offline_never_issues_a_framing_fallback():
    result = coordinator.compose("test", mode="portrait", pose_options=["自然偏重心"])
    assert result["pose"] is result["framing"] is None
    assert result["provider"] == "local"


def test_near_full_frame_does_not_erase_a_clear_local_subject():
    local = (0.1, 0.24, 0.61)
    assert merge_framing(local, (0.02, 0.02, 0.90))[0] == local


def test_compose_pose_mode_includes_pose_tips():
    result = coordinator.compose(
        image_b64="",
        features=_features(),
        mode="pose",
        pose_deltas={"left_arm": 24, "head": 4},
    )
    assert any("左臂" in t for t in result["tips"])
    assert {a["agent"] for a in result["agents"]} >= {"framing", "stylist", "pose"}


def test_api_endpoint_requires_auth_and_shape(client, auth_headers):
    unauthorized = client.post("/api/agent/compose", json={})
    assert unauthorized.status_code == 401

    resp = client.post(
        "/api/agent/compose",
        headers=auth_headers,
        json={
            "image_b64": "",
            "features": _features(),
            "client_crop": [0.2, 0.25, 0.6],
            "mode": "compose",
        },
    )
    assert resp.status_code == 200, resp.text
    body = resp.json()
    assert body["framing"]["source"] == "client"
    assert isinstance(body["agents"], list) and body["agents"]

def test_cloud_prefer_accepts_far_crop():
    """云端主导时，即使与端上框相差很远也要采纳云端的（这是"另一套构图"的重点）"""
    result = coordinator.compose(
        image_b64="",
        features=_features(),
        client_crop=[0.1, 0.1, 0.7],
        prefer="cloud",
    )
    # 云端不可用时，端上框作为"离线兜底"返回（source=client-fallback）
    assert result["framing"] is not None
    assert result["framing"]["source"] in ("client-fallback", "cloud")
    # 且端上框不参与云端决策：framing agent 这次应当失败（没模型）
    framing_agents = [a for a in result["agents"] if a["agent"] == "framing"]
    assert framing_agents and framing_agents[0]["ok"] is False


def test_balanced_prefer_still_rejects_far_cloud_crop():
    """balanced 模式下维持老规则：IoU 不够就回退端上"""
    client = (0.05, 0.05, 0.5)
    far = (0.45, 0.45, 0.5)
    assert merge_framing(client, far)[1] == "client-rejected-cloud"


def test_subject_hint_is_accepted_and_does_not_crash():
    """用户点选主体时，接口要能收下并正常返回（模型不可用则回退端上）"""
    result = coordinator.compose(
        image_b64="",
        features=_features(),
        client_crop=[0.3, 0.3, 0.5],
        prefer="cloud",
        subject_hint=[0.25, 0.7],
    )
    assert result["framing"] is not None
    framing_agents = [a for a in result["agents"] if a["agent"] == "framing"]
    assert framing_agents


def test_compose_both_mode_runs_all_three_agents():
    """mode=both 同时启动 framing / stylist / pose 三个 Agent 并发协同。"""
    result = coordinator.compose(
        image_b64="",
        features=_features(),
        scene="人像",
        mode="both",
        pose_deltas={"head": 18, "torso": -15},
    )
    names = {a["agent"] for a in result["agents"]}
    assert {"framing", "stylist", "pose"} <= names
    assert any("头部" in t or "身体" in t for t in result["tips"])


def test_agent_compose_and_run_report_write_audit_records(client, auth_headers):
    """多智能体协同与端侧 Agent 运行轨迹都写入 ai_process_records 审计表。"""
    resp = client.post(
        "/api/agent/compose",
        headers=auth_headers,
        json={
            "image_b64": "",
            "features": _features(),
            "mode": "both",
            "pose_deltas": {"head": 20},
        },
    )
    assert resp.status_code == 200

    run_resp = client.post(
        "/api/ai/agent/runs",
        headers=auth_headers,
        json={
            "run_id": "test-run-001",
            "planner_source": "rule",
            "status": "success",
            "duration_ms": 420,
            "quality_before": 62,
            "quality_after": 78,
            "reflected": True,
            "steps": [{"tool": "auto_exposure", "status": "ok", "duration_ms": 110}],
        },
    )
    assert run_resp.status_code == 200
    assert run_resp.json()["id"] > 0

    records = client.get("/api/ai/records?limit=10", headers=auth_headers).json()
    types = {r["process_type"] for r in records}
    assert "agent_compose" in types
    assert "agent_run" in types


def test_multi_tone_captions_vary_by_tone_and_seed(client, auth_headers):
    """不同文风（tone）与换一批（seed）返回对应风格的候选文案。"""
    r_min = client.post(
        "/api/ai/caption",
        headers=auth_headers,
        json={"image_url": "/static/uploads/demo.jpg", "location_name": "北京", "tone": "minimal", "seed": 0},
    )
    r_poe = client.post(
        "/api/ai/caption",
        headers=auth_headers,
        json={"image_url": "/static/uploads/demo.jpg", "location_name": "北京", "tone": "poetic", "seed": 0},
    )
    r_next = client.post(
        "/api/ai/caption",
        headers=auth_headers,
        json={"image_url": "/static/uploads/demo.jpg", "location_name": "北京", "tone": "minimal", "seed": 1},
    )
    assert r_min.status_code == 200 and r_poe.status_code == 200 and r_next.status_code == 200
    assert r_min.json()["candidates"] != r_poe.json()["candidates"]
    assert r_min.json()["candidates"] != r_next.json()["candidates"]


def test_async_superres_job_lifecycle(client, auth_headers, sample_jpeg):
    """异步超分接口立即返回 job_id，轮询最终收敛到 done 并返回高像素成片。"""
    import time as _time

    urls = []
    for i in range(2):
        up = client.post(
            "/api/upload",
            headers=auth_headers,
            files={"file": (f"sr_{i}.jpg", sample_jpeg, "image/jpeg")},
        )
        assert up.status_code == 200
        urls.append(up.json()["url"])

    sub = client.post(
        "/api/ai/superres/jobs",
        headers=auth_headers,
        json={"image_urls": urls, "model": "none", "target_mp": 50},
    )
    assert sub.status_code == 200, sub.text
    job_id = sub.json()["job_id"]
    assert job_id

    final = None
    for _ in range(40):
        poll = client.get(f"/api/ai/superres/jobs/{job_id}", headers=auth_headers)
        assert poll.status_code == 200
        body = poll.json()
        if body["status"] in ("done", "failed"):
            final = body
            break
        _time.sleep(0.1)

    assert final is not None and final["status"] == "done", final
    assert final["progress"] == 100
    assert "/static/uploads/" in final["result"]["output_url"]


def test_soft_delete_preserves_uploaded_file(client, auth_headers, sample_jpeg):
    """软删除作品后保留磁盘原图以便审计/恢复，不会造成缩略图 404。"""
    from app.config import UPLOAD_DIR

    up = client.post(
        "/api/upload",
        headers=auth_headers,
        files={"file": ("keep_soft.jpg", sample_jpeg, "image/jpeg")},
    ).json()
    post = client.post(
        "/api/posts",
        headers=auth_headers,
        json={"image_url": up["url"]},
    ).json()
    assert client.delete(f"/api/posts/{post['id']}", headers=auth_headers).status_code == 200
    filename = up["url"].rsplit("/", 1)[-1]
    assert (UPLOAD_DIR / filename).is_file()


def test_recommend_filter_endpoint_uses_thumbnail_and_guards_style_drift(client, auth_headers, sample_jpeg, monkeypatch):
    """缩略图自动滤镜筛选接口应返回合法候选 look_id、整合微调提示词，并拦截含改画风词的微调文本。"""
    import base64
    from app.services import llm

    thumb_b64 = base64.b64encode(sample_jpeg).decode()
    candidates = [
        {"id": "S01", "label": "原图", "desc": "保留原始色彩"},
        {"id": "S08", "label": "富士胶片", "desc": "青绿层次 · 克制蓝色"},
        {"id": "S14", "label": "清透日光", "desc": "明亮清透 · 自然暖光"},
    ]

    # 1. 模拟 DeepSeek / 视觉模型返回合法滤镜 + 正常写实微调词
    monkeypatch.setattr(llm, "LLM_ENABLED", True)
    monkeypatch.setattr(
        llm,
        "chat_json",
        lambda *a, **kw: '{"look_id":"S08","reason":"绿植与通透日光适合富士胶片","tweak_prompt":"压住高光并保留暗部植被层次"}',
    )
    resp = client.post(
        "/api/ai/recommend-filter",
        headers=auth_headers,
        json={"image_b64": thumb_b64, "stats": {"mean_luma": 0.48}, "candidates": candidates},
    )
    assert resp.status_code == 200
    data = resp.json()
    assert data["look_id"] == "S08"
    assert data["look_label"] == "富士胶片"
    assert "高光" in data["tweak_prompt"]

    # 2. 若大模型吐出画风漂移词（如赛博朋克），自动回退为安全写实微调词
    monkeypatch.setattr(
        llm,
        "chat_json",
        lambda *a, **kw: '{"look_id":"S14","reason":"光线均衡","tweak_prompt":"改成赛博朋克动漫风"}',
    )
    resp2 = client.post(
        "/api/ai/recommend-filter",
        headers=auth_headers,
        json={"image_b64": thumb_b64, "stats": {"mean_luma": 0.48}, "candidates": candidates},
    )
    assert resp2.status_code == 200
    data2 = resp2.json()
    assert data2["look_id"] == "S14"
    assert "赛博朋克" not in data2["tweak_prompt"]
    assert "动漫" not in data2["tweak_prompt"]
