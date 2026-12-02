"""HTTP API (ADR-001): POST /analyze with the raw image as the body, returns AnalyzeResponse JSON
(see contract/analyze-response.sample.json and core/api/AnalyzeContract.kt).

Run:  FISHID_SPECIES=../testdata/species-north-tw.csv uvicorn fishid.app:app --host 0.0.0.0 --port 8000
Env:  FISHID_LAYERS   comma list of bioclip,claude (default: claude)
      FISHID_SPECIES  regional species CSV (scientific_name,zh_tw_name,observations)
      ANTHROPIC_API_KEY for the claude layer
"""
import os

import cv2
import numpy as np
from fastapi import FastAPI, HTTPException, Request

from . import __version__
from .aruco import find_card
from .species_list import Species, load

CLAUDE_CANDIDATES = 15     # candidates passed to Claude when BioCLIP has ranked them
FALLBACK_CANDIDATES = 150  # most-observed regional species when there is no BioCLIP ranking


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
            versions["bioclip"] = "imageomics/bioclip-2"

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
        if not species:
            raise RuntimeError("the bioclip layer needs FISHID_SPECIES")
        bioclip = BioclipLayer(species)
    if "claude" in layers:
        from .claude_layer import ClaudeLayer
        claude = ClaudeLayer()
    return Pipeline(species, bioclip, claude)


def create_app(pipeline: Pipeline | None = None) -> FastAPI:
    api = FastAPI(title="fishid", version=__version__)
    state = {"pipeline": pipeline}

    def get_pipeline() -> Pipeline:
        if state["pipeline"] is None:
            state["pipeline"] = build_pipeline_from_env()
        return state["pipeline"]

    @api.get("/health")
    def health():
        return {"ok": True, "version": __version__}

    @api.post("/analyze")
    async def analyze(request: Request):
        body = await request.body()
        if not body:
            raise HTTPException(400, "empty body: send the image bytes")
        img = cv2.imdecode(np.frombuffer(body, np.uint8), cv2.IMREAD_COLOR)
        if img is None:
            raise HTTPException(415, "could not decode image")
        return get_pipeline().analyze(img)

    return api


app = create_app()
