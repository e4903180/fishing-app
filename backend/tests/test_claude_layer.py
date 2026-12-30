import json
from types import SimpleNamespace

import numpy as np
import pytest

from fishid.claude_layer import ClaudeLayer, build_request
from fishid.errors import AnalyzeError
from fishid.species_list import Species


def fake_message(payload, stop_reason="end_turn"):
    return SimpleNamespace(stop_reason=stop_reason, model="claude-opus-5-5",
                           content=[SimpleNamespace(type="thinking", thinking=""),
                                    SimpleNamespace(type="text", text=json.dumps(payload))])


PAYLOAD = {
    "species": [{"scientific_name": "Oplegnathus fasciatus", "confidence": 0.8}],
    "fish_visible": True,
    "snout": {"x": 0.1, "y": 0.5}, "tail": {"x": 0.9, "y": 0.5},
    "ruler_visible": True,
    "ruler_a": {"x": 0.1, "y": 0.9}, "ruler_b": {"x": 0.6, "y": 0.9}, "ruler_mm_between": 200,
    "explanation": "有七條黑色橫帶。",
}


class FakeClient:
    def __init__(self, message):
        self.calls = []
        self.beta = SimpleNamespace(messages=SimpleNamespace(create=self._create))
        self.message = message

    def _create(self, **kw):
        self.calls.append(kw)
        return self.message


def test_coordinates_scale_back_to_original_pixels():
    img = np.zeros((2000, 4000, 3), np.uint8)  # bigger than MAX_EDGE: gets downscaled for the API
    client = FakeClient(fake_message(PAYLOAD))
    r = ClaudeLayer(client).analyze(img, [Species("Oplegnathus fasciatus", "石鯛")])
    assert r.endpoints == {"snoutX": 400.0, "snoutY": 1000.0, "tailX": 3600.0, "tailY": 1000.0}
    assert r.ruler.points == [400.0, 1800.0, 2400.0, 1800.0] and r.ruler.mm == 200
    assert r.ranking == [{"scientificName": "Oplegnathus fasciatus", "score": 0.8}]


def test_request_shape():
    req = build_request(np.zeros((100, 100, 3), np.uint8), [Species("A a", "甲")])
    assert req["model"] == "claude-opus-5-5"
    assert req["thinking"] == {"type": "adaptive"}
    assert req["output_config"]["format"]["type"] == "json_schema"
    assert req["fallbacks"] == "default"
    content = req["messages"][0]["content"]
    assert content[0]["type"] == "image" and "A a (甲)" in content[1]["text"]


def test_refusal_raises():
    with pytest.raises(AnalyzeError):
        ClaudeLayer(FakeClient(fake_message(PAYLOAD, "refusal"))).analyze(np.zeros((10, 10, 3), np.uint8), [])


def test_no_ruler_no_fish():
    p = dict(PAYLOAD, fish_visible=False, ruler_visible=False)
    r = ClaudeLayer(FakeClient(fake_message(p))).analyze(np.zeros((10, 10, 3), np.uint8), [])
    assert r.endpoints is None and r.ruler is None


IMG = np.zeros((1000, 2000, 3), np.uint8)


@pytest.mark.parametrize("key", ["snout", "tail"])
def test_fish_point_in_pixels_is_dropped_not_clamped(key):
    r = ClaudeLayer(FakeClient(fake_message(dict(PAYLOAD, **{key: {"x": 812, "y": 300}})))).analyze(IMG, [])
    assert r.endpoints is None and r.ruler is not None and r.ranking


def test_ruler_point_out_of_range_is_dropped():
    r = ClaudeLayer(FakeClient(fake_message(dict(PAYLOAD, ruler_b={"x": 1200, "y": 0.9})))).analyze(IMG, [])
    assert r.ruler is None and r.endpoints is not None


def test_point_just_past_the_edge_is_clamped():
    r = ClaudeLayer(FakeClient(fake_message(dict(PAYLOAD, tail={"x": 1.01, "y": 0.5})))).analyze(IMG, [])
    assert r.endpoints["tailX"] == 2000.0


@pytest.mark.parametrize("content", [[], [SimpleNamespace(type="text", text="not json")],
                                     [SimpleNamespace(type="text", text="{}")]])
def test_malformed_answer_is_reported(content):
    message = SimpleNamespace(stop_reason="end_turn", model="m", content=content)
    with pytest.raises(AnalyzeError) as e:
        ClaudeLayer(FakeClient(message)).analyze(IMG, [])
    assert e.value.status == 502


def failing_client(handler):
    """The real SDK on a fake transport: nothing leaves the machine."""
    import anthropic
    import httpx2 as httpx  # the HTTP client the anthropic SDK uses
    return anthropic.Anthropic(api_key="sk-ant-SECRET", max_retries=0,
                               http_client=httpx.Client(transport=httpx.MockTransport(handler)))


@pytest.mark.parametrize("api_status,status", [(401, 503), (403, 503), (429, 503), (400, 502), (529, 502)])
def test_api_errors_get_a_safe_message(api_status, status):
    import httpx2 as httpx  # the HTTP client the anthropic SDK uses
    client = failing_client(lambda req: httpx.Response(api_status, json={"error": {"message": "internal detail"}}))
    with pytest.raises(AnalyzeError) as e:
        ClaudeLayer(client).analyze(IMG, [])
    assert e.value.status == status
    assert "SECRET" not in e.value.detail and "internal detail" not in e.value.detail


def test_timeout_and_connection_errors():
    import httpx2 as httpx  # the HTTP client the anthropic SDK uses

    def timeout(req):
        raise httpx.ReadTimeout("t", request=req)

    def refused(req):
        raise httpx.ConnectError("c", request=req)

    for handler, status in ((timeout, 504), (refused, 502)):
        with pytest.raises(AnalyzeError) as e:
            ClaudeLayer(failing_client(handler)).analyze(IMG, [])
        assert e.value.status == status


def test_retries_fit_in_the_apps_timeout():
    from fishid.claude_layer import MAX_RETRIES, TIMEOUT_S
    assert TIMEOUT_S * (MAX_RETRIES + 1) < 120
