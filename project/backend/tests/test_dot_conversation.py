"""Dot 连续对话、流式接口、地点与意图卡片的回归用例。"""
import json
from unittest.mock import MagicMock

import pytest

from app.services import llm, photo_assistant as dot

HISTORY = [
    {"role": "user", "content": "我想去南京拍照，玄武湖的夜景"},
    {"role": "assistant", "content": "可以拍城墙倒影。\n\n要不要我帮你把玄武湖夜景排进当天的完整路线里？"},
]


def test_acceptance_is_contextual(monkeypatch):
    monkeypatch.setattr(llm, "is_available", lambda: False)
    reply = dot.chat_with_dot(db=MagicMock(), message="好的", history=HISTORY)
    assert "玄武湖" in reply["reply"] and "日落" in reply["reply"]
    assert "好嘞" not in reply["reply"] and "\n\n" in reply["reply"]
    for text, history in [("好的", []), ("谢谢", HISTORY), ("收到", HISTORY),
                          ("好", [{"role": "assistant", "content": "今天天气晴。"}])]:
        assert dot.chat_with_dot(db=MagicMock(), message=text, history=history)["provider"] == "social"


@pytest.mark.parametrize(("text", "intent"), [("我想拍摄夜景", "night"), ("我想要深色模式", "dark"),
    ("我想拍人像", "portrait"), ("我想拍摄抓拍运动", "fast"), ("不想拍夜景", ""),
    ("把这张照片调成深色模式", ""), ("我不要打开水印", "")])
def test_preset(text, intent):
    action = dot.resolve_app_intent(text)
    assert (action or {}).get("extra", "") == intent
    assert not action or action["type"] == "prepare"


@pytest.mark.parametrize(("message", "city"), [
    ("我想去南京", "南京市"), ("从泰州去南京拍夜景", "南京市"), ("我想去南京路步行街", None),
    ("我想去南京师范大学泰州学院", None), ("上海市黄浦区南京东路", "上海市"),
])
def test_destination(message, city):
    assert dot._destination(message) == city


def test_stream_merges_fragments_and_filters_internal_thinking():
    response = MagicMock()
    fragments = [
        {"reasoning_content": "internal"},
        {"content": "今天"},
        {"content": "出发"},
        {"tool_calls": [{"index": 0, "id": "a", "function": {"name": "resolve_app_", "arguments": '{"intent":'}}]},
        {"tool_calls": [{"index": 0, "function": {"name": "intent", "arguments": '"night"}'}}]},
    ]
    response.iter_lines.return_value = [
        b"data: " + json.dumps({"choices": [{"delta": delta}]}).encode() for delta in fragments
    ] + [b"data: [DONE]"]
    shown = []
    result = llm._read_tool_stream(response, shown.append)
    assert shown == ["今天", "今天出发"]
    assert result["tool_calls"][0]["function"] == {"name": "resolve_app_intent", "arguments": '{"intent":"night"}'}
    response.iter_lines.return_value = [b'data: {"choices":[{"delta":{"content":"partial"}}]}']
    with pytest.raises(llm.LlmUnavailable):
        llm._read_tool_stream(response, shown.append)


def test_agent_continues_trip_and_prefers_destination(monkeypatch):
    monkeypatch.setattr(llm, "is_available", lambda: True)
    def chat(messages, **kw):
        if messages[-1]["role"] == "user":
            assert "继续" in messages[-1]["content"] or "落实" in messages[-1]["content"]
            assert "南京" in messages[-1]["content"]
            return {"tool_calls": [
                {"id": "a", "function": {"name": "get_astronomy_forecast", "arguments": '{"city":"泰州"}'}},
                {"id": "b", "function": {"name": "resolve_app_intent", "arguments": '{"intent":"night"}'}},
            ]}
        kw["on_text"]("先去玄武湖")
        kw["on_text"]("先去玄武湖\n[ACTION:cam")
        return {"content": "先去玄武湖\n[ACTION:camera]"}
    monkeypatch.setattr(llm, "chat_with_tools", chat)
    events = []
    reply = dot.chat_with_dot(db=MagicMock(), message="好的", history=HISTORY,
                              emit=lambda kind, value: events.append((kind, value)))
    assert reply["astronomy"]["city"].startswith("南京")
    assert [a["extra"] for a in reply["actions"]] == ["night"]
    assert ("tool", "天文推算") in events
    assert ("text", "先去玄武湖") in events and "[" not in str([v for k, v in events if k == "text"][0])
    assert all("ACTION" not in v for k, v in events if k == "text")


def test_spots_have_the_matching_post_id():
    db = MagicMock()
    db.query.return_value.filter.return_value.order_by.return_value.limit.return_value.all.return_value = [
        ("南京市玄武湖", 32.07, 118.8, "原图", 15, 42),
        ("南京市玄武湖", 32.07, 118.8, "原图", 3, 96),
        ("江苏省泰州市海陵区南京师范大学泰州学院", 32.45, 119.92, "原图", 300, 17)
    ]
    result = dot.find_nearby_spots(db, "南京市", 32.07, 118.8)
    assert len(result) == 1 and result[0]["post_id"] == 42 and result[0]["post_count"] == 2


def test_stream_route(monkeypatch):
    from fastapi import FastAPI
    from fastapi.testclient import TestClient
    from app.routers import ai
    app = FastAPI()
    app.include_router(ai.router)
    app.dependency_overrides[ai.get_current_user] = lambda: MagicMock(id=123)
    app.dependency_overrides[ai.get_db] = lambda: MagicMock()
    session = MagicMock()
    monkeypatch.setattr(ai, "sessionmaker", lambda **kwargs: lambda: session)
    monkeypatch.setattr(llm, "is_available", lambda: True)
    def chat(messages, **kwargs):
        kwargs["on_text"]("第一")
        kwargs["on_text"]("第一段\n\n第二段")
        return {"content": "第一段\n\n第二段"}
    monkeypatch.setattr(llm, "chat_with_tools", chat)
    response = TestClient(app).post("/api/ai/chat/stream", json={"message": "怎么拍夜景"})
    assert response.status_code == 200
    events = [json.loads(line) for line in response.iter_lines() if line]
    assert events[0]["kind"] == "status" and events[-1]["kind"] == "done"
    assert [e["value"] for e in events if e["kind"] == "text"] == ["第一", "第一段\n\n第二段"]
    assert events[-1]["value"]["actions"][0]["extra"] == "night"
    session.__enter__.return_value.commit.assert_called_once()
