"""端云协同 16-bit 线性 RAW 夜景 & HDR 增强服务与接口测试。"""
from __future__ import annotations

import cv2
import numpy as np

from app.services.raw_night import enhance_linear_night_or_hdr


def _make_16bit_dark_room_with_bright_screen_png(w: int = 160, h: int = 120) -> bytes:
    """构造 16-bit 线性大光比图（暗室暗墙 0.015 + 中央高亮电脑白屏 1.50，约 10 档光比）。"""
    lin = np.full((h, w, 3), 0.014, dtype=np.float32)
    # 暗室砖墙细微纹理
    lin[::6, :, :] *= 1.35
    # 中央极亮电脑屏幕 + 屏幕上深色文字条纹
    lin[35:85, 40:120, :] = 1.55
    lin[48:52, 50:110, :] = 0.45
    lin[62:66, 50:100, :] = 0.45
    # 编码为 max_val=2.0 的 16-bit 无损 PNG
    u16 = np.clip(lin / 2.0 * 65535.0, 0, 65535).astype(np.uint16)
    ok, enc = cv2.imencode(".png", u16)
    assert ok
    return enc.tobytes()


def test_raw_night_16bit_lifts_dark_room_and_keeps_bright_screen_readable():
    png_bytes = _make_16bit_dark_room_with_bright_screen_png()
    res = enhance_linear_night_or_hdr(png_bytes, mode="night", max_val=2.0, frames_merged=4, boost=1.0)

    assert res.bit_depth == 16
    assert res.width == 160 and res.height == 120
    assert len(res.ev_stops) == 4
    assert res.dynamic_range_stops >= 5.0

    # 暗室左上角背景在普通 0EV sRGB 下约 32；经 Mertens 16-bit 融合应被明显提亮（> 65）
    dark_wall_mean = float(res.bgr[5:25, 5:25].mean())
    assert dark_wall_mean > 60.0, f"暗墙应明显提亮，实际={dark_wall_mean:.1f}"

    # 中央高亮屏幕背景与深色文字行之间应保持清晰可读反差（绝不死白成一片）
    screen_bg = float(res.bgr[40:44, 55:105].mean())
    screen_text = float(res.bgr[48:52, 55:105].mean())
    assert screen_bg - screen_text > 25.0, f"亮屏文字应清晰可读，bg={screen_bg:.1f}, text={screen_text:.1f}"


def test_raw_hdr_endpoint_returns_result_and_logs_record(client, auth_header):
    png_bytes = _make_16bit_dark_room_with_bright_screen_png(128, 96)
    resp = client.post(
        "/api/ai/night",
        headers=auth_header,
        files={"file": ("linear16.png", png_bytes, "image/png")},
        data={"mode": "night", "max_val": "2.0", "frames_merged": "3", "boost": "1.0"},
    )
    assert resp.status_code == 200, resp.text
    data = resp.json()
    assert data["bit_depth"] == 16
    assert data["frames_merged"] == 3
    assert data["width"] == 128 and data["height"] == 96
    assert data["output_url"].startswith("/uploads/")
    assert data["process_id"] > 0
    assert "mertens" in data["provider"]
