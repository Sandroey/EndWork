"""Dot 摄影聊天助手（自动压缩上下文 / 天象与日落 / 附近打卡地 / 器材 / 设置跳转 / 领域护栏）
与任务模式即梦优化提示词 + 材质画风拦截的单元测试。
"""
from __future__ import annotations

import datetime as dt

import pytest

from app.services import agent_edit, llm, photo_assistant, style_guard


class TestAstronomyAndCompression:
    def test_solar_times_and_azimuth_are_realistic(self) -> None:
        # 2026-12-23 冬至前后，南京/泰州一带日出约 07:00，日落约 17:04，西偏南
        brief = photo_assistant.compute_astronomy_brief(
            "泰州市", 32.4558, 119.9231, dt.date(2026, 12, 23), include_long_horizon=True
        )
        assert brief["sunrise"].startswith("07:") or brief["sunrise"].startswith("06:5")
        assert brief["sunset"].startswith("17:") or brief["sunset"].startswith("16:5")
        assert "西偏南" in brief["sunset_azimuth"]
        assert "光照度" in brief["moon_phase"]
        assert brief["upcoming_events"], "应返回近期流星雨/日月食预告"

    def test_auto_context_compression_triggers_past_threshold(self, monkeypatch) -> None:
        monkeypatch.setattr(llm, "LLM_ENABLED", False)
        history = []
        for i in range(5):
            history.append({"role": "user", "content": f"我在南京准备周末拍日落，预算 12000 选相机第 {i} 轮"})
            history.append({"role": "assistant", "content": f"推荐索尼 A7C2 搭配紫金山或鱼嘴公园机位 {i}"})

        summary, recent, compressed = photo_assistant.maybe_compress_context(history, "")
        assert compressed is True
        assert len(recent) == photo_assistant.KEEP_RECENT_MESSAGES
        assert "南京" in summary or "曾咨询" in summary

    def test_off_topic_guard_blocks_unrelated_and_allows_photo(self) -> None:
        assert photo_assistant.is_clearly_off_topic("帮我写一段 Python 快速排序代码", [], "") is True
        assert photo_assistant.is_clearly_off_topic("明天买什么股票赚钱", [], "") is True
        assert photo_assistant.is_clearly_off_topic("今天南京日落几点，附近哪拍最好看", [], "") is False
        assert photo_assistant.is_clearly_off_topic("索尼 A7M4 参数和价格", [], "") is False
        assert photo_assistant.is_clearly_off_topic("署名水印怎么开启", [], "") is False


class TestChatApi:
    def test_map_and_voice_have_matching_client_destinations(self) -> None:
        for question, target, label in [
            ("本地地图在哪里", "map", "地图"),
            ("如何使用语音输入", "ai_task", "工作"),
        ]:
            actions = photo_assistant.detect_app_actions(question, [target, target])
            assert [it["target"] for it in actions] == [target]
            reply = photo_assistant._local_dot_reply(question, None, [], actions, "")[0]
            assert label in reply and label in actions[0]["label"]

    def test_chat_off_topic_politely_refuses(self, client, auth_headers, monkeypatch) -> None:
        monkeypatch.setattr(llm, "LLM_ENABLED", False)
        resp = client.post(
            "/api/ai/chat",
            headers=auth_headers,
            json={"message": "教我怎么炒股和解微积分方程"},
        )
        assert resp.status_code == 200
        data = resp.json()
        assert data["refused_off_topic"] is True
        assert "摄影" in data["reply"]

    def test_chat_astronomy_and_nearby_spots(self, client, auth_headers, monkeypatch) -> None:
        monkeypatch.setattr(llm, "LLM_ENABLED", False)
        resp = client.post(
            "/api/ai/chat",
            headers=auth_headers,
            json={
                "message": "今天日落几点，近期有流星雨或月食吗？推荐附近最佳打卡地",
                "latitude": 32.0603,
                "longitude": 118.7969,
                "location_name": "南京市",
                "local_date": "2026-12-23",
            },
        )
        assert resp.status_code == 200
        data = resp.json()
        assert data["refused_off_topic"] is False
        assert data["astronomy"] is not None
        assert data["astronomy"]["city"] == "南京市"
        assert data["astronomy"]["sunset"]
        assert data["astronomy"]["upcoming_events"]

    def test_chat_gear_specs_and_price(self, client, auth_headers, monkeypatch) -> None:
        monkeypatch.setattr(llm, "LLM_ENABLED", False)
        resp = client.post(
            "/api/ai/chat",
            headers=auth_headers,
            json={"message": "索尼 A7M4 的参数和价格怎么样？"},
        )
        assert resp.status_code == 200
        data = resp.json()
        assert data["refused_off_topic"] is False
        assert "¥" in data["reply"] or "A7M4" in data["reply"]

    def test_chat_app_setting_returns_jump_action(self, client, auth_headers, monkeypatch) -> None:
        monkeypatch.setattr(llm, "LLM_ENABLED", False)
        resp = client.post(
            "/api/ai/chat",
            headers=auth_headers,
            json={"message": "留白里的署名水印和深色主题在哪里开启？"},
        )
        assert resp.status_code == 200
        data = resp.json()
        assert data["refused_off_topic"] is False
        targets = [a["target"] for a in data["actions"]]
        assert "settings" in targets
        assert data["astronomy"] is None
        assert data["nearby_spots"] == []

    @pytest.mark.parametrize("ack", ["好", "好的", "OK", "ok", "好的，谢谢！", "收到", "明白了", "谢谢"])
    def test_chat_polite_ack_is_not_refused_and_skips_location_astro(
        self, client, auth_headers, monkeypatch, ack: str
    ) -> None:
        monkeypatch.setattr(llm, "LLM_ENABLED", False)
        resp = client.post(
            "/api/ai/chat",
            headers=auth_headers,
            json={
                "message": ack,
                "history": [
                    {"role": "user", "content": "索尼 A7M4 参数和价格"},
                    {"role": "assistant", "content": "3300 万全画幅，参考价 ¥13,500–¥14,800。"},
                ],
            },
        )
        assert resp.status_code == 200
        data = resp.json()
        assert data["refused_off_topic"] is False
        assert data["astronomy"] is None
        assert data["nearby_spots"] == []
        assert "无关" not in data["reply"]

    def test_chat_gear_question_does_not_invoke_astro_or_spots(self, client, auth_headers, monkeypatch) -> None:
        monkeypatch.setattr(llm, "LLM_ENABLED", False)
        called = {"astro": False, "spots": False}
        monkeypatch.setattr(
            photo_assistant,
            "compute_astronomy_brief",
            lambda *a, **kw: called.__setitem__("astro", True) or {},
        )
        monkeypatch.setattr(
            photo_assistant,
            "find_nearby_spots",
            lambda *a, **kw: called.__setitem__("spots", True) or [],
        )
        resp = client.post(
            "/api/ai/chat",
            headers=auth_headers,
            json={"message": "索尼 A7C2 和富士 X-T5 怎么选？"},
        )
        assert resp.status_code == 200
        assert called["astro"] is False
        assert called["spots"] is False

    def test_plain_dot_output_parses_tags_and_strips_markdown(self) -> None:
        text, refused, targets = photo_assistant._parse_plain_dot_output(
            "**尼康 Z50**：2090 万 APS-C 微单，轻便好用。\n[ACTION:settings,camera]"
        )
        assert refused is False
        assert targets == ["settings", "camera"]
        assert "**" not in text
        assert "[ACTION:" not in text

        text2, refused2, targets2 = photo_assistant._parse_plain_dot_output(
            "不好意思，我只回答摄影相关问题哦～\n[OFF_TOPIC]"
        )
        assert refused2 is True
        assert targets2 == []
        assert "[OFF_TOPIC]" not in text2

    def test_agent_requests_client_location_tool_then_computes_tomorrow_sunset(
        self, client, auth_headers, monkeypatch
    ) -> None:
        monkeypatch.setattr(llm, "LLM_ENABLED", True)

        # 第 1 次请求：无 GPS，Agent 决定调用 get_user_location → 后端返回 need_client_tool="get_user_location"
        monkeypatch.setattr(
            llm,
            "chat_with_tools",
            lambda *a, **kw: {
                "role": "assistant",
                "content": "",
                "tool_calls": [
                    {"id": "call_loc_1", "type": "function", "function": {"name": "get_user_location", "arguments": "{}"}}
                ],
            },
        )
        r1 = client.post(
            "/api/ai/chat",
            headers=auth_headers,
            json={"message": "明天什么时候落日？", "local_date": "2026-12-23", "location_attempted": False},
        )
        assert r1.status_code == 200
        d1 = r1.json()
        assert d1["need_client_tool"] == "get_user_location"

        # 第 2 次请求：客户端回传 GPS → Agent 依次执行 get_user_location → get_astronomy_forecast(date_offset_days=1) → 最终答复
        step = {"n": 0}

        def fake_react(*a, **kw):
            step["n"] += 1
            if step["n"] == 1:
                return {
                    "role": "assistant",
                    "content": "",
                    "tool_calls": [
                        {"id": "c1", "type": "function", "function": {"name": "get_user_location", "arguments": "{}"}}
                    ],
                }
            if step["n"] == 2:
                return {
                    "role": "assistant",
                    "content": "",
                    "tool_calls": [
                        {
                            "id": "c2",
                            "type": "function",
                            "function": {
                                "name": "get_astronomy_forecast",
                                "arguments": '{"city":"泰州市","date_offset_days":1,"include_events":false}',
                            },
                        }
                    ],
                }
            return {
                "role": "assistant",
                "content": "泰州明天（12月24日）日落约 17:00，建议 16:10 开始守黄金时刻。",
            }

        monkeypatch.setattr(llm, "chat_with_tools", fake_react)
        r2 = client.post(
            "/api/ai/chat",
            headers=auth_headers,
            json={
                "message": "明天什么时候落日？",
                "local_date": "2026-12-23",
                "latitude": 32.4558,
                "longitude": 119.9231,
                "location_name": "江苏省泰州市海陵区",
                "location_attempted": True,
            },
        )
        assert r2.status_code == 200
        d2 = r2.json()
        assert d2["need_client_tool"] == ""
        assert d2["astronomy"] is not None
        assert d2["astronomy"]["date"] == "2026-12-24"
        assert d2["astronomy"]["city"] == "泰州市"
        assert "手机定位" in d2["tools_used"]
        assert "天文推算" in d2["tools_used"]


class TestJimengTaskOptimizer:
    @pytest.mark.parametrize(
        "bad_prompt",
        [
            "把这张人像变成毛毡羊毛毡材质",
            "整张照片改成陶瓷质感雕塑",
            "把风景做成乐高积木风",
            "转换成吉卜力动漫风格",
            "变成水彩手绘插画",
        ],
    )
    def test_blocks_material_and_style_changes(self, bad_prompt: str) -> None:
        assert style_guard.detect_style_intent(bad_prompt) is not None
        plan = agent_edit.make_jimeng_plan(bad_prompt)
        assert plan["action"] == "reject"
        assert "不通过" in plan["reply"] or "画风" in plan["reason"] or "材质" in plan["reason"]

    def test_optimizes_valid_photorealistic_prompt_locally(self, monkeypatch) -> None:
        monkeypatch.setattr(llm, "LLM_ENABLED", False)
        plan = agent_edit.make_jimeng_plan("去掉背景里的路人，让夕阳光更暖一点")
        assert plan["action"] != "reject"
        assert len(plan["edit_prompt"]) >= 25
        assert style_guard.detect_style_intent(plan["edit_prompt"]) is None
