"""HTTP API (ADR-001): POST /analyze with the raw image as the body, returns AnalyzeResponse JSON
(see contract/analyze-response.sample.json and core/api/AnalyzeContract.kt).

Run:  FISHID_SPECIES=../testdata/open/species-north-tw.csv uvicorn fishid.app:app --host 0.0.0.0 --port 8000
Env:  FISHID_LAYERS   comma list of bioclip,claude (default: claude)
      FISHID_SPECIES  regional species CSV (scientific_name,zh_tw_name,observations);
                      with the bioclip layer the packaged northern Taiwan list is the default
      ANTHROPIC_API_KEY for the claude layer

Failures come back as {"detail": "<message for the user>"} with a 4xx/5xx status.
"""
import logging
import os
import threading

import cv2
import numpy as np
from fastapi import FastAPI, HTTPException, Request
from fastapi.concurrency import run_in_threadpool
from fastapi.responses import JSONResponse

from . import __version__
from .aruco import find_card
from .errors import AnalyzeError
from .species_list import Species, load

CLAUDE_CANDIDATES = 15     # candidates passed to Claude when BioCLIP has ranked them
FALLBACK_CANDIDATES = 150  # most-observed regional species when there is no BioCLIP ranking
MAX_BODY_BYTES = 64 * 1024 * 1024

DEFAULT_SPECIES = os.path.join(os.path.dirname(__file__), "data", "species-north-tw.csv")

log = logging.getLogger("uvicorn.error")


class Pipeline:
    def __init__(self, species: list[Species], bioclip=None, claude=None):
        self.species = species
        self.by_name = {s.scientific_name.lower(): s for s in species}
        self.bioclip = bioclip
        self.claude = claude

    def analyze(self, image_bgr: np.ndarray) -> dict:
        rankings, versions = {}, {"backend": __version__}
        reference = find_card(image_bgr)
        endpoints, explanation = None, None

        if self.bioclip is not None:
            rankings["bioclip"] = self.bioclip.rank(image_bgr)
            versions["bioclip"] = getattr(self.bioclip, "version", "unknown")

        if self.claude is not None:
            if "bioclip" in rankings:
                names = [r["scientificName"].lower() for r in rankings["bioclip"]][:CLAUDE_CANDIDATES]
                candidates = [self.by_name.get(n, Species(n)) for n in names]
            else:
                candidates = self.species[:FALLBACK_CANDIDATES]
            c = self.claude.analyze(image_bgr, candidates)
            rankings["claude"] = c.ranking
            endpoints, explanation = c.endpoints, c.explanation
            if reference is None and c.ruler is not None:
                reference = c.ruler
            versions["claude"] = c.model

        names = {c["scientificName"] for lst in rankings.values() for c in lst}
        common = {n: self.by_name[n.lower()].zh_tw_name for n in sorted(names)
                  if n.lower() in self.by_name and self.by_name[n.lower()].zh_tw_name}
        return {
            "rankings": rankings,
            "fishEndpoints": endpoints,
            "reference": reference.to_json() if reference else None,
            "explanation": explanation,
            "commonNames": common,
            "versions": versions,
        }


def build_pipeline_from_env() -> Pipeline:
    species_path = os.environ.get("FISHID_SPECIES")
    species = load(species_path) if species_path else []
    layers = {x.strip() for x in os.environ.get("FISHID_LAYERS", "claude").split(",") if x.strip()}
    bioclip = claude = None
    if "bioclip" in layers:
        from .bioclip_layer import BioclipLayer
        species = species or load(DEFAULT_SPECIES)
        bioclip = BioclipLayer(species)
    if "claude" in layers:
        from .claude_layer import ClaudeLayer
        claude = ClaudeLayer()
    return Pipeline(species, bioclip, claude)


async def read_body(request: Request) -> bytes:
    """The request body, refusing to buffer more than MAX_BODY_BYTES."""
    body = bytearray()
    async for chunk in request.stream():
        body += chunk
        if len(body) > MAX_BODY_BYTES:
            raise AnalyzeError(413, "照片檔案太大")
    return bytes(body)


def decode(body: bytes) -> np.ndarray:
    try:
        img = cv2.imdecode(np.frombuffer(body, np.uint8), cv2.IMREAD_COLOR)  # applies EXIF rotation
    except cv2.error:  # e.g. more pixels than OPENCV_IO_MAX_IMAGE_PIXELS
        img = None
    if img is None:
        raise AnalyzeError(415, "無法讀取這張照片，請改用 JPEG 或 PNG")
    return img


def create_app(pipeline: Pipeline | None = None) -> FastAPI:
    api = FastAPI(title="fishid", version=__version__)
    state = {"pipeline": pipeline}
    build_lock = threading.Lock()

    def get_pipeline() -> Pipeline:
        with build_lock:
            if state["pipeline"] is None:
                try:
                    state["pipeline"] = build_pipeline_from_env()
                except Exception as e:
                    log.exception("could not build the pipeline")
                    raise AnalyzeError(503, "後端設定有問題，請看後端的紀錄") from e
            return state["pipeline"]

    @api.exception_handler(AnalyzeError)
    async def analyze_error(_: Request, e: AnalyzeError):
        log.warning("analyze failed: %d %s (cause: %s)", e.status, e.detail, type(e.__cause__).__name__)
        return JSONResponse({"detail": e.detail}, status_code=e.status)

    @api.exception_handler(Exception)
    async def unexpected_error(_: Request, e: Exception):  # uvicorn still logs the traceback
        return JSONResponse({"detail": "後端發生錯誤，請看後端的紀錄"}, status_code=500)

    @api.get("/health")
    def health():
        return {"ok": True, "version": __version__}

    @api.post("/analyze")
    async def analyze(request: Request):
        body = await read_body(request)
        if not body:
            raise HTTPException(400, "empty body: send the image bytes")
        # Recognition takes seconds: keep it off the event loop so other requests still get answers.
        return await run_in_threadpool(lambda: get_pipeline().analyze(decode(body)))

    return api


app = create_app()
