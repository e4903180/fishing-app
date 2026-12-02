"""Claude layer (ADR-002): looks at the photo and the candidate list, then returns a ranking,
the snout and tail tips, and a ruler reading if a measuring ruler is visible.

Coordinates come back normalised to 0..1 and are converted to original-image pixels here,
so the photo can be downscaled before sending.
"""
import base64
import json
import os
from dataclasses import dataclass, field

import cv2
import numpy as np

from .aruco import Reference
from .species_list import Species

MODEL = os.environ.get("FISHID_CLAUDE_MODEL", "claude-opus-5-5")
EFFORT = os.environ.get("FISHID_CLAUDE_EFFORT", "medium")
MAX_EDGE = 1568  # longest edge sent to the API

SYSTEM = """You identify fish caught by recreational anglers in northern Taiwan from a single photo.
Rank the most likely species. Prefer names from the candidate list; you may add a species that is not
on the list only when you are confident the list is missing it. Give at most 5 species, best first,
with a probability-like confidence between 0 and 1.
Locate the tip of the snout and the end of the tail fin (total length) as normalised image
coordinates (0..1, origin top-left). If the fish is not fully visible, set fish_visible to false.
If a measuring ruler or tape is lying beside the fish, give two points on its scale that you can read
clearly and as far apart as possible, with the distance between them in millimetres; otherwise set
ruler_visible to false. Do not guess a ruler reading you cannot read.
Explain the identification in one or two sentences of Traditional Chinese (Taiwan)."""

SCHEMA = {
    "type": "object",
    "properties": {
        "species": {
            "type": "array",
            "items": {
                "type": "object",
                "properties": {
                    "scientific_name": {"type": "string"},
                    "confidence": {"type": "number"},
                },
                "required": ["scientific_name", "confidence"],
                "additionalProperties": False,
            },
        },
        "fish_visible": {"type": "boolean"},
        "snout": {"$ref": "#/$defs/point"},
        "tail": {"$ref": "#/$defs/point"},
        "ruler_visible": {"type": "boolean"},
        "ruler_a": {"$ref": "#/$defs/point"},
        "ruler_b": {"$ref": "#/$defs/point"},
        "ruler_mm_between": {"type": "number"},
        "explanation": {"type": "string"},
    },
    "required": ["species", "fish_visible", "snout", "tail", "ruler_visible", "ruler_a", "ruler_b",
                 "ruler_mm_between", "explanation"],
    "additionalProperties": False,
    "$defs": {
        "point": {
            "type": "object",
            "properties": {"x": {"type": "number"}, "y": {"type": "number"}},
            "required": ["x", "y"],
            "additionalProperties": False,
        }
    },
}


@dataclass
class ClaudeResult:
    ranking: list = field(default_factory=list)        # [{"scientificName", "score"}]
    endpoints: dict | None = None                      # {"snoutX", "snoutY", "tailX", "tailY"} in pixels
    ruler: Reference | None = None
    explanation: str = ""
    model: str = MODEL


def encode_for_api(image_bgr: np.ndarray) -> tuple[str, str]:
    h, w = image_bgr.shape[:2]
    scale = min(1.0, MAX_EDGE / max(h, w))
    if scale < 1.0:
        image_bgr = cv2.resize(image_bgr, (int(w * scale), int(h * scale)), interpolation=cv2.INTER_AREA)
    ok, buf = cv2.imencode(".jpg", image_bgr, [cv2.IMWRITE_JPEG_QUALITY, 90])
    assert ok
    return "image/jpeg", base64.standard_b64encode(buf.tobytes()).decode("ascii")


def candidate_text(candidates: list[Species]) -> str:
    lines = [f"- {s.scientific_name}" + (f" ({s.zh_tw_name})" if s.zh_tw_name else "") for s in candidates]
    return "Candidate species (regional list, most likely first):\n" + "\n".join(lines)


def build_request(image_bgr: np.ndarray, candidates: list[Species]) -> dict:
    media_type, data = encode_for_api(image_bgr)
    return dict(
        model=MODEL,
        max_tokens=16000,
        system=SYSTEM,
        thinking={"type": "adaptive"},
        output_config={"effort": EFFORT, "format": {"type": "json_schema", "schema": SCHEMA}},
        betas=["server-side-fallback-2026-07-01"],
        fallbacks="default",
        messages=[{
            "role": "user",
            "content": [
                {"type": "image", "source": {"type": "base64", "media_type": media_type, "data": data}},
                {"type": "text", "text": candidate_text(candidates)},
            ],
        }],
    )


def parse_response(message, width: int, height: int) -> ClaudeResult:
    if message.stop_reason == "refusal":
        raise RuntimeError("Claude declined this photo")
    if message.stop_reason == "max_tokens":
        raise RuntimeError("Claude output was cut off (max_tokens)")
    text = next(b.text for b in message.content if b.type == "text")
    out = json.loads(text)

    def px(p):
        return min(max(p["x"], 0.0), 1.0) * width, min(max(p["y"], 0.0), 1.0) * height

    result = ClaudeResult(
        ranking=[{"scientificName": s["scientific_name"], "score": float(s["confidence"])} for s in out["species"]][:5],
        explanation=out.get("explanation", ""),
        model=getattr(message, "model", MODEL),
    )
    if out["fish_visible"]:
        (sx, sy), (tx, ty) = px(out["snout"]), px(out["tail"])
        result.endpoints = {"snoutX": sx, "snoutY": sy, "tailX": tx, "tailY": ty}
    if out["ruler_visible"] and out["ruler_mm_between"] > 0:
        (ax, ay), (bx, by) = px(out["ruler_a"]), px(out["ruler_b"])
        result.ruler = Reference("ruler", [ax, ay, bx, by], float(out["ruler_mm_between"]))
    return result


class ClaudeLayer:
    name = "claude"

    def __init__(self, client=None):
        if client is None:
            import anthropic
            client = anthropic.Anthropic()
        self.client = client

    def analyze(self, image_bgr: np.ndarray, candidates: list[Species]) -> ClaudeResult:
        h, w = image_bgr.shape[:2]
        message = self.client.beta.messages.create(**build_request(image_bgr, candidates))
        return parse_response(message, w, h)
