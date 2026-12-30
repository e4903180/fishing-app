"""Claude layer (ADR-002): looks at the photo and the candidate list, then returns a ranking,
the snout and tail tips, and a ruler reading if a measuring ruler is visible.

Coordinates come back normalised to 0..1 and are converted to original-image pixels here,
so the photo can be downscaled before sending.
"""
import base64
import json
import math
import os
from dataclasses import dataclass, field

import cv2
import numpy as np

from .aruco import Reference
from .errors import AnalyzeError
from .species_list import Species

MODEL = os.environ.get("FISHID_CLAUDE_MODEL", "claude-opus-5-5")
EFFORT = os.environ.get("FISHID_CLAUDE_EFFORT", "medium")
MAX_EDGE = 1568  # longest edge sent to the API
# Together under the app's 120 s read timeout, so the app hears about a failure instead of hanging up first.
TIMEOUT_S = 50.0
MAX_RETRIES = 1
COORD_TOLERANCE = 0.02  # how far outside 0..1 a point may be and still count as on the edge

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
        image_bgr = cv2.resize(image_bgr, (max(1, int(w * scale)), max(1, int(h * scale))), interpolation=cv2.INTER_AREA)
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
        raise AnalyzeError(502, "Claude 拒絕分析這張照片，請換一張")
    if message.stop_reason == "max_tokens":
        raise AnalyzeError(502, "Claude 的回答不完整，請再試一次")
    try:
        return _parse_answer(message, width, height)
    except (StopIteration, ValueError, KeyError, TypeError, AttributeError) as e:
        raise AnalyzeError(502, "Claude 的回答格式不對，請再試一次") from e


def _parse_answer(message, width: int, height: int) -> ClaudeResult:
    text = next(b.text for b in message.content if b.type == "text")
    out = json.loads(text)

    def px(p):
        """Pixels, or None if the point is not in normalised coordinates (e.g. Claude answered in pixels).
        Clamping such a point would give a confident but wrong length (ADR-003: ask, don't guess)."""
        if not all(-COORD_TOLERANCE <= p[k] <= 1 + COORD_TOLERANCE for k in ("x", "y")):
            return None
        return min(max(p["x"], 0.0), 1.0) * width, min(max(p["y"], 0.0), 1.0) * height

    result = ClaudeResult(
        ranking=[{"scientificName": s["scientific_name"], "score": float(s["confidence"])} for s in out["species"]][:5],
        explanation=out.get("explanation", ""),
        model=getattr(message, "model", MODEL),
    )
    if out["fish_visible"]:
        snout, tail = px(out["snout"]), px(out["tail"])
        if snout and tail:
            result.endpoints = {"snoutX": snout[0], "snoutY": snout[1], "tailX": tail[0], "tailY": tail[1]}
    mm = out["ruler_mm_between"]
    if out["ruler_visible"] and math.isfinite(mm) and mm > 0:
        a, b = px(out["ruler_a"]), px(out["ruler_b"])
        if a and b:
            result.ruler = Reference("ruler", [*a, *b], float(mm))
    return result


class ClaudeLayer:
    name = "claude"

    def __init__(self, client=None):
        if client is None:
            import anthropic
            client = anthropic.Anthropic(timeout=TIMEOUT_S, max_retries=MAX_RETRIES)
        self.client = client

    def analyze(self, image_bgr: np.ndarray, candidates: list[Species]) -> ClaudeResult:
        h, w = image_bgr.shape[:2]
        request = build_request(image_bgr, candidates)
        try:
            message = self.client.beta.messages.create(**request)
        except Exception as e:
            raise _as_analyze_error(e) from e
        return parse_response(message, w, h)


def _as_analyze_error(e: Exception) -> Exception:
    """A message for the user. Anything unexpected is returned unchanged, so it stays a logged 500."""
    import anthropic

    if isinstance(e, (anthropic.AuthenticationError, anthropic.PermissionDeniedError)) or (
            isinstance(e, TypeError) and "authentication method" in str(e)):  # the SDK's "no key set" error
        return AnalyzeError(503, "後端沒有設定有效的 Claude API 金鑰")
    if isinstance(e, anthropic.RateLimitError):
        return AnalyzeError(503, "Claude API 用量已達上限，請稍後再試")
    if isinstance(e, anthropic.APITimeoutError):
        return AnalyzeError(504, "Claude 太久沒有回應，請再試一次")
    if isinstance(e, anthropic.APIConnectionError):
        return AnalyzeError(502, "後端連不上 Claude，請檢查電腦的網路")
    if isinstance(e, anthropic.APIStatusError):
        return AnalyzeError(502, f"Claude API 回報錯誤（HTTP {e.status_code}）")
    return e
