import json
import os
import struct
import threading
import zlib
from concurrent.futures import ThreadPoolExecutor

import cv2
import numpy as np
from fastapi.testclient import TestClient

from fishid import app as app_module
from fishid.app import Pipeline, create_app
from fishid.aruco import Reference
from fishid.claude_layer import ClaudeResult
from fishid.errors import AnalyzeError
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


class Failing:
    def __init__(self, error):
        self.error = error

    def analyze(self, img, candidates):
        raise self.error


def test_layer_failure_reaches_the_app_as_json():
    client = TestClient(create_app(Pipeline([], None, Failing(AnalyzeError(503, "訊息")))))
    r = post(client, scene_with_card())
    assert r.status_code == 503 and r.json() == {"detail": "訊息"}


def test_unexpected_error_hides_internals():
    client = TestClient(create_app(Pipeline([], None, Failing(ValueError("/home/x secret")))), raise_server_exceptions=False)
    r = post(client, scene_with_card())
    assert r.status_code == 500 and "secret" not in r.text and "detail" in r.json()


def test_bad_config_is_a_clear_503(monkeypatch):
    monkeypatch.setenv("FISHID_SPECIES", "/no/such/file.csv")
    r = post(TestClient(create_app()), scene_with_card())
    assert r.status_code == 503 and "/no/such" not in r.text


def test_too_large_body_is_refused(monkeypatch):
    monkeypatch.setattr(app_module, "MAX_BODY_BYTES", 1000)
    r = TestClient(create_app(Pipeline([], None, None))).post("/analyze", content=b"x" * 1001)
    assert r.status_code == 413


def test_huge_dimensions_are_refused_without_decoding():
    def chunk(kind, data):
        return struct.pack(">I", len(data)) + kind + data + struct.pack(">I", zlib.crc32(kind + data))
    png = (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 40000, 40000, 1, 0, 0, 0, 0))
           + chunk(b"IDAT", zlib.compress(b"\0" * 5001)) + chunk(b"IEND", b""))
    assert TestClient(create_app(Pipeline([], None, None))).post("/analyze", content=png).status_code == 415


def test_exif_rotation_is_applied():
    """Phones store portrait photos sideways plus an EXIF flag; all coordinates must be in the upright image."""
    seen = {}

    class Shape(StubClaude):
        def analyze(self, img, candidates):
            seen["shape"] = img.shape[:2]
            return super().analyze(img, candidates)

    ok, buf = cv2.imencode(".jpg", np.full((200, 300, 3), 90, np.uint8))
    tiff = b"II*\0" + struct.pack("<IHHHIHHI", 8, 1, 0x0112, 3, 1, 6, 0, 0)
    exif = b"Exif\0\0" + tiff
    jpg = buf.tobytes()
    jpg = jpg[:2] + b"\xff\xe1" + struct.pack(">H", len(exif) + 2) + exif + jpg[2:]
    assert TestClient(create_app(Pipeline([], None, Shape()))).post("/analyze", content=jpg).status_code == 200
    assert seen["shape"] == (300, 200)


def test_health_answers_while_a_photo_is_being_analyzed():
    started, release = threading.Event(), threading.Event()

    class Slow(StubClaude):
        def analyze(self, img, candidates):
            started.set()
            assert release.wait(10)
            return super().analyze(img, candidates)

    with TestClient(create_app(Pipeline([], None, Slow()))) as client:
        with ThreadPoolExecutor(2) as pool:
            photo = pool.submit(post, client, scene_with_card())
            try:
                assert started.wait(5)
                assert pool.submit(client.get, "/health").result(timeout=5).status_code == 200
            finally:
                release.set()
            assert photo.result(timeout=10).status_code == 200
