import json
from types import SimpleNamespace

import numpy as np
import pytest

from fishid.claude_layer import ClaudeLayer, build_request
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
    with pytest.raises(RuntimeError):
        ClaudeLayer(FakeClient(fake_message(PAYLOAD, "refusal"))).analyze(np.zeros((10, 10, 3), np.uint8), [])


def test_no_ruler_no_fish():
    p = dict(PAYLOAD, fish_visible=False, ruler_visible=False)
    r = ClaudeLayer(FakeClient(fake_message(p))).analyze(np.zeros((10, 10, 3), np.uint8), [])
    assert r.endpoints is None and r.ruler is None
