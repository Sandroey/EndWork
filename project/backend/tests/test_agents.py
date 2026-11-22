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
    # 非方形按平均边长处理
    l, t, side = normalize_crop([0.1, 0.1, 0.5, 0.7])
    assert abs(side - 0.6) < 1e-6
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


def test_compose_returns_style_even_when_model_off():
    result = coordinator.compose("", _features(), scene="夜景")
    assert result["style"], "断网时也要有风格标签"
    assert result["framing"] is None or result["framing"]["source"] in ("client", "cloud")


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
