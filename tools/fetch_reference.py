#!/usr/bin/env python3
"""Collect reference photos for the regional species, plus the GBIF name of every candidate.

Reference photos are examples the recogniser may look at ("this is what species X looks like").
They are never scored. Observers who have a photo in tune or test are excluded, so a reference
photo cannot show the same fish as a scored one. CC0 / CC BY / CC BY-NC only.

GBIF names matter because BioCLIP 2 learned its names from the GBIF backbone, while the species
list uses iNaturalist names (for example Scaphesthes barbatula = Onychostoma barbatulum).

Writes under --out: photos/, reference.csv (photo, species, licence, author), names.csv
(scientific_name, gbif_name).
"""
import argparse
import csv
import json
import os
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor

from fetch_open_testset import LICENSES, USER_AGENT, get
from fetch_species_study import EAST_ASIA, download, h, resolve, usable_photo


def gbif_name(name):
    url = "https://api.gbif.org/v1/species/match?" + urllib.parse.urlencode(dict(name=name, **{"class": "Actinopterygii"}, kingdom="Animalia"))
    for attempt in range(3):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": USER_AGENT}), timeout=30) as r:
                m = json.load(r)
            return m.get("species", "") if m.get("matchType") in ("EXACT", "FUZZY") and m.get("rank") == "SPECIES" else ""
        except Exception as e:  # noqa: BLE001
            err = e
    raise RuntimeError(f"GBIF failed for {name}: {err}")


def pick(taxon_id, n, blocked):
    base = dict(taxon_id=taxon_id, quality_grade="research", photo_license=LICENSES, per_page=100, order_by="votes")
    chosen, seen = [], set(blocked)
    for box in (EAST_ASIA, {}):
        results = get("observations", **base, **box)["results"]
        for obs in sorted(results, key=lambda o: h("ref-v1", o["id"])):
            p = usable_photo(obs)
            if p and obs["user"]["id"] not in seen and len(chosen) < n:
                seen.add(obs["user"]["id"])
                chosen.append((obs, p))
        if len(chosen) >= n:
            break
    return chosen


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--study", required=True)
    ap.add_argument("--out", required=True)
    ap.add_argument("--species", type=int, default=500, help="most-observed candidates to cover, besides the angler list")
    ap.add_argument("--per-species", type=int, default=10)
    a = ap.parse_args()
    os.makedirs(os.path.join(a.out, "photos"), exist_ok=True)

    def read(name):
        with open(os.path.join(a.study, name), encoding="utf-8") as f:
            return list(csv.DictReader(f))

    cands = read("candidates.csv")
    blocked = {int(r["observer"]) for r in read("manifest.csv")}
    with ThreadPoolExecutor(6) as ex:
        names = list(ex.map(gbif_name, [c["scientific_name"] for c in cands]))
    with open(os.path.join(a.out, "names.csv"), "w", newline="", encoding="utf-8") as f:
        csv.writer(f).writerows([["scientific_name", "gbif_name"], *zip([c["scientific_name"] for c in cands], names)])
    for c, n in zip(cands, names):
        if n and n != c["scientific_name"] and c["angler"] == "1":
            print(f"GBIF name differs: {c['scientific_name']} -> {n}")
    print(f"GBIF: {sum(1 for n in names if n)} matched, {sum(1 for c, n in zip(cands, names) if n and n != c['scientific_name'])} differ")

    ranked = sorted(cands, key=lambda c: -(int(c["observations"]) + int(c["observations_taiwan"])))
    chosen = {c["scientific_name"] for c in ranked[: a.species]} | {c["scientific_name"] for c in cands if c["angler"] == "1"}
    rows = []
    for name in sorted(chosen):
        t = resolve(name)
        if t is None:
            print(f"UNRESOLVED {name}")
            continue
        for obs, p in pick(t["id"], a.per_species, blocked):
            rows.append([f"{obs['id']}.jpg", name, p["license_code"], p.get("attribution", ""), obs.get("uri", ""), p["url"].replace("/square.", "/medium.")])
    with ThreadPoolExecutor(4) as ex:
        ok = list(ex.map(download, [(r[5], os.path.join(a.out, "photos", r[0])) for r in rows]))
    rows = [r for r, good in zip(rows, ok) if good]
    with open(os.path.join(a.out, "reference.csv"), "w", newline="", encoding="utf-8") as f:
        csv.writer(f).writerows([["photo", "species", "license", "attribution", "observation_url", "photo_url"], *rows])
    print(f"{len(rows)} reference photos of {len({r[1] for r in rows})} species")


if __name__ == "__main__":
    main()
