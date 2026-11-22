"""现场教练 / 美学评分接口的测试

覆盖的是"断网也要能用"这条硬要求：
    · LLM 关闭时 /api/ai/coach 必须返回本地阈值话术，不能 500
    · 缺字段、乱传值（字符串、null）也不能炸
    · 姿态模式下"角度差 → 中文"的映射要对（抬高/放低、度数）
    · 同一个特征连问两次，第二次应命中缓存（provider 变 cache）
    · /api/ai/aesthetic 在没有可用图片时退回端上分数

注意：测试环境 conftest 里 LLM_ENABLED=false，所以这里天然走本地分支。
"""
from __future__ import annotations

import pytest

from app.services import coach as coach_service


@pytest.fixture(autouse=True)
def _clean_cache():
    coach_service.clear_cache()
    yield
    coach_service.clear_cache()


def _features(**overrides):
    base = {
        "subject_x": 0.18,
        "subject_y": 0.55,
        "tilt_degrees": 3.0,
        "score": 65,
        "coverage": 0.12,
        "edge_cut": 0.05,
        "balance": 0.05,
        "rules": {"thirds": 42, "level": 74, "balance": 88, "edge": 95, "subject": 100},
    }
    base.update(overrides)
    return base


def test_coach_returns_local_tips_when_llm_off(client, auth_headers):
    resp = client.post(
        "/api/ai/coach",
        headers=auth_headers,
        json={"features": _features(), "mode": "compose", "scene": "风景"},
    )
    assert resp.status_code == 200, resp.text
    body = resp.json()
    assert body["tips"], "必须给出至少一条建议"
    assert body["provider"] in ("local", "cache")
    # 3° 倾斜必须被点出来
    assert any("回正" in tip or "地平线" in tip for tip in body["tips"])
    assert 0.0 <= body["confidence"] <= 1.0


def test_coach_handles_garbage_without_500(client, auth_headers):
    resp = client.post(
        "/api/ai/coach",
        headers=auth_headers,
        json={"features": {"subject_x": "abc", "score": None}, "mode": "compose"},
    )
    # Pydantic 会拦住非法类型 → 422 是可接受的；关键是不能 500
    assert resp.status_code in (200, 422)


def test_coach_pose_mode_maps_angles_to_words(client, auth_headers):
    resp = client.post(
        "/api/ai/coach",
        headers=auth_headers,
        json={
            "features": _features(tilt_degrees=0.0, rules={"thirds": 100, "level": 100,
                                                           "edge": 100, "balance": 100}),
            "mode": "pose",
            "pose_deltas": {"left_arm": 24, "right_elbow": -8},
        },
    )
    assert resp.status_code == 200
    tips = resp.json()["tips"]
    assert any("左臂" in t and "抬高" in t for t in tips), tips
    # 小于 12° 的偏差不该出现（阈值：太小的差别说了等于噪音）
    assert not any("右肘" in t for t in tips), tips


def test_coach_cache_hit_second_time(client, auth_headers):
    payload = {"features": _features(), "mode": "compose"}
    first = client.post("/api/ai/coach", headers=auth_headers, json=payload).json()
    second = client.post("/api/ai/coach", headers=auth_headers, json=payload).json()
    assert first["cached"] is False
    assert second["cached"] is True
    assert first["tips"] == second["tips"]


def test_coach_needs_auth(client):
    resp = client.post("/api/ai/coach", json={"features": _features()})
    assert resp.status_code == 401


def test_aesthetic_falls_back_to_camera_score(client, auth_headers):
    resp = client.post(
        "/api/ai/aesthetic",
        headers=auth_headers,
        json={"image_url": "", "features": _features(score=72)},
    )
    assert resp.status_code == 200, resp.text
    body = resp.json()
    assert body["score"] == 72, "没有可用图片时应回退到端上分数"
    assert body["provider"] in ("local", "cache")


def test_local_coach_never_empty():
    """极端输入也要有话可说（防止相机拿到空数组后无提示）"""
    for features in ({}, {"score": 0}, {"tilt_degrees": 0, "rules": {}}):
        result = coach_service.local_coach(features)
        assert result["tips"]
        assert result["style"]