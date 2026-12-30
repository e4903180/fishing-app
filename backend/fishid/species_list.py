"""Regional species list (ADR-002): CSV with scientific_name,zh_tw_name,observations."""
import csv
from dataclasses import dataclass


@dataclass(frozen=True)
class Species:
    scientific_name: str
    zh_tw_name: str = ""


def load(path: str, limit: int | None = None) -> list[Species]:
    with open(path, encoding="utf-8-sig") as f:
        rows = [r for r in csv.DictReader(f) if r.get("scientific_name")]
    out = [Species(r["scientific_name"].strip(), (r.get("zh_tw_name") or "").strip()) for r in rows]
    if not out:
        raise ValueError(f"no species in {path}: expected a scientific_name column")
    return out[:limit] if limit else out
