import json
import os

import cv2
from fastapi.testclient import TestClient

from fishid.app import Pipeline, create_app
from fishid.aruco import Reference
from fishid.claude_layer import ClaudeResult
from fishid.species_list import Species
from tests.test_aruco import scene_with_card

ROOT = os.path.dirname(os.path.dirname(os.path.dirname(os.path.abspath(__file__))))


class StubBioclip:
    def rank(self, img):
        return [{"scientificName": "B b", "score": 0.7}, {"scientificName": "A a", "score": 0.2}]


class StubClaude:
    def __init__(self):
        self.candidates = None

    def analyze(self, img, candidates):
        self.candidates = candidates
        return ClaudeResult(ranking=[{"scientificName": "A a", "score": 0.9}],
                            endpoints={"snoutX": 1.0, "snoutY": 2.0, "tailX": 3.0, "tailY": 4.0},
                            ruler=Reference("ruler", [0, 0, 0, 100], 50), explanation="x")


def post(client, img):
    ok, buf = cv2.imencode(".jpg", img)
    return client.post("/analyze", content=buf.tobytes(), headers={"Content-Type": "image/jpeg"})


def test_aruco_wins_over_ruler_and_bioclip_narrows_claude():
    claude = StubClaude()
    species = [Species("A a", "甲"), Species("B b", "乙"), Species("C c")]
    client = TestClient(create_app(Pipeline(species, StubBioclip(), claude)))
    r = post(client, scene_with_card())
    assert r.status_code == 200
    body = r.json()
    assert body["reference"]["kind"] == "aruco"
    assert set(body["rankings"]) == {"bioclip", "claude"}
    assert [s.scientific_name for s in claude.candidates] == ["B b", "A a"]
    assert claude.candidates[0].zh_tw_name == "乙"


def test_ruler_used_without_card():
    import numpy as np
    client = TestClient(create_app(Pipeline([], None, StubClaude())))
    body = post(client, np.full((200, 300, 3), 90, np.uint8)).json()
    assert body["reference"] == {"kind": "ruler", "points": [0.0, 0.0, 0.0, 100.0], "mm": 50.0}


def test_bad_image():
    client = TestClient(create_app(Pipeline([], None, None)))
    assert client.post("/analyze", content=b"not an image").status_code == 415
    assert client.post("/analyze", content=b"").status_code == 400


def test_response_keys_match_shared_contract():
    with open(os.path.join(ROOT, "contract", "analyze-response.sample.json"), encoding="utf-8") as f:
        sample = json.load(f)
    client = TestClient(create_app(Pipeline([Species("A a")], StubBioclip(), StubClaude())))
    body = post(client, scene_with_card()).json()
    assert set(body) == set(sample)
    assert set(body["fishEndpoints"]) == set(sample["fishEndpoints"])
    assert set(body["reference"]) == set(sample["reference"])
    assert set(body["rankings"]["claude"][0]) == set(sample["rankings"]["claude"][0])


def test_common_names_from_species_list():
    species = [Species("A a", "甲"), Species("B b", "乙"), Species("C c")]
    client = TestClient(create_app(Pipeline(species, StubBioclip(), StubClaude())))
    assert post(client, scene_with_card()).json()["commonNames"] == {"A a": "甲", "B b": "乙"}
