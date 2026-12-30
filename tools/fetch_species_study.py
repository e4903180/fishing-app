#!/usr/bin/env python3
"""Collect openly licensed photos of northern-Taiwan angling species, split into tune / test.

Why not fetch_open_testset.py alone: BioCLIP 2 was trained on the 2024-05-01 GBIF snapshot,
which contains iNaturalist research-grade photos. Scoring on those photos measures memory,
not recognition. This tool only takes observations uploaded to iNaturalist after that date.

Rules
- one photo per observation, at most one observation per observer per species
- an observer belongs to exactly one split (hash of the observer id), so the same fish, boat or
  aquarium cannot appear in both tune and test
- photos annotated "dead" (catch-like) first, up to half of the quota, then the nearest region:
  Taiwan, East Asia, world
- CC0 / CC BY / CC BY-NC only

Writes under --out: photos/, tune.csv and test.csv (fishbench truth format), manifest.csv
(licence, author, region, dead flag), candidates.csv (regional species with taxonomy).
"""
import argparse
import csv
import hashlib
import os
import sys
import urllib.request
from collections import defaultdict
from concurrent.futures import ThreadPoolExecutor

from fetch_open_testset import LICENSES, NORTH_TW, USER_AGENT, get

FISH = 47178
TRAINED_UNTIL = "2024-05-01"  # GBIF snapshot used by TreeOfLife-200M / BioCLIP 2
CREATED_AFTER = "2024-05-02"
TAIWAN = dict(swlat=21.8, swlng=119.2, nelat=25.7, nelng=122.3)
EAST_ASIA = dict(swlat=10.0, swlng=105.0, nelat=42.0, nelng=146.0)
REGIONS = [("taiwan", TAIWAN), ("east_asia", EAST_ASIA), ("world", {})]
RANKS = ("kingdom", "phylum", "class", "order", "family", "genus")
OK_LICENSES = set(LICENSES.split(","))


def h(*parts):
    return int(hashlib.sha256("|".join(map(str, parts)).encode()).hexdigest()[:12], 16)


def split_of(observer_id):
    return "tune" if h("split-v1", observer_id) % 2 == 0 else "test"


def resolve(name):
    """Current iNaturalist taxon for a name; follows synonyms."""
    data = get("taxa", q=name, rank="species", is_active="true", per_page=10, locale="zh-TW")
    fish = [t for t in data["results"] if FISH in t.get("ancestor_ids", [])]
    for t in fish:
        if t["name"].lower() == name.lower():
            return t
    for t in fish:
        if (t.get("matched_term") or "").lower() == name.lower():
            return t
    return None


def species_counts(box):
    out, page = {}, 1
    while True:
        data = get("observations/species_counts", taxon_id=FISH, quality_grade="research", hrank="species",
                   lrank="species", per_page=500, page=page, locale="zh-TW", **box)
        for r in data["results"]:
            t = r["taxon"]
            out[t["id"]] = (t["name"], t.get("preferred_common_name") or "", r["count"])
        if page * 500 >= data["total_results"] or not data["results"]:
            return out
        page += 1


def taxonomy(ids):
    out = {}
    ids = list(ids)
    for i in range(0, len(ids), 30):
        data = get("taxa/" + ",".join(map(str, ids[i:i + 30])), locale="en")
        for t in data["results"]:
            row = {a["rank"]: a["name"] for a in t.get("ancestors", []) if a["rank"] in RANKS}
            row["en_name"] = t.get("preferred_common_name") or ""
            out[t["id"]] = row
    return out


def usable_photo(obs):
    for p in obs.get("photos", [])[:1]:  # first photo only: the one the observer chose as main
        if p.get("license_code") in OK_LICENSES and p.get("url"):
            return p
    return None


def pick(taxon_id, per_split):
    chosen, seen = defaultdict(list), set()

    def take(results, region, dead, cap):
        for obs in sorted(results, key=lambda o: h("order-v1", o["id"])):
            user = obs["user"]["id"]
            p = usable_photo(obs)
            s = split_of(user)
            if p is None or user in seen or len(chosen[s]) >= cap:
                continue
            seen.add(user)
            chosen[s].append((obs, p, region, dead))

    base = dict(taxon_id=taxon_id, quality_grade="research", photo_license=LICENSES,
                created_d1=CREATED_AFTER, per_page=100, order_by="created_at", order="desc")
    for dead, cap in ((True, (per_split + 1) // 2), (False, per_split)):
        for region, box in REGIONS:
            if all(len(chosen[s]) >= cap for s in ("tune", "test")):
                break
            extra = dict(term_id=17, term_value_id=19) if dead else {}  # Alive or Dead = Dead
            take(get("observations", **base, **box, **extra)["results"], region, dead, cap)
    return chosen


def download(job):
    url, path = job
    if os.path.exists(path):
        return True
    for _ in range(3):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": USER_AGENT}), timeout=60) as r:
                data = r.read()
            with open(path, "wb") as f:
                f.write(data)
            return True
        except Exception as e:  # noqa: BLE001
            err = e
    print(f"skip {url}: {err}", file=sys.stderr)
    return False


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--out", required=True)
    ap.add_argument("--species-file", default=os.path.join(os.path.dirname(__file__), "angler_species_north_tw.csv"))
    ap.add_argument("--per-split", type=int, default=6)
    a = ap.parse_args()
    os.makedirs(os.path.join(a.out, "photos"), exist_ok=True)

    with open(a.species_file, encoding="utf-8") as f:
        wanted = list(csv.DictReader(f))
    box, box_licensed, taiwan = species_counts(NORTH_TW), species_counts({**NORTH_TW, "photo_license": LICENSES}), species_counts(TAIWAN)
    print(f"species seen: north box {len(box)} (openly licensed photos: {len(box_licensed)}), Taiwan {len(taiwan)}")

    rows, targets = [], {}
    for w in wanted:
        t = resolve(w["scientific_name"])
        if t is None:
            print(f"UNRESOLVED {w['scientific_name']}")
            continue
        targets[t["id"]] = (t["name"], w["zh_tw_name"])
        chosen = pick(t["id"], a.per_split)
        print(f"{w['scientific_name']} -> {t['name']}: tune {len(chosen['tune'])}, test {len(chosen['test'])}")
        for s, items in chosen.items():
            for obs, p, region, dead in items:
                rows.append(dict(photo=f"{obs['id']}.jpg", split=s, species=t["name"], region=region, dead=int(dead),
                                 observer=obs["user"]["id"], created=obs["created_at"][:10], license=p["license_code"],
                                 attribution=p.get("attribution", ""), observation_url=obs.get("uri", ""),
                                 photo_url=p["url"].replace("/square.", "/medium.")))

    with ThreadPoolExecutor(4) as ex:
        ok = list(ex.map(download, [(r["photo_url"], os.path.join(a.out, "photos", r["photo"])) for r in rows]))
    rows = [r for r, good in zip(rows, ok) if good]

    def write(name, header, data):
        with open(os.path.join(a.out, name), "w", newline="", encoding="utf-8") as f:
            w = csv.writer(f)
            w.writerow(header)
            w.writerows(data)

    write("manifest.csv", list(rows[0]), [list(r.values()) for r in rows])
    for s in ("tune", "test"):
        write(f"{s}.csv", ["photo", "species", "length_mm", "weight_g"], [[r["photo"], r["species"], "", ""] for r in rows if r["split"] == s])

    ids = set(box) | set(taiwan) | set(targets)
    tax = taxonomy(ids)
    out = []
    for i in ids:
        name, zh, _ = box.get(i) or taiwan.get(i) or (*targets[i], 0)
        zh = targets[i][1] if i in targets else zh
        n, nl, tw = (d.get(i, ("", "", 0))[2] for d in (box, box_licensed, taiwan))
        out.append([name, zh, n, nl, tw, int(i in targets), tax.get(i, {}).get("en_name", "")] + [tax.get(i, {}).get(r, "") for r in RANKS])
    out.sort(key=lambda r: (-r[2], -r[4], r[0]))
    write("candidates.csv", ["scientific_name", "zh_tw_name", "observations", "observations_licensed", "observations_taiwan", "angler", "en_name", *RANKS], out)
    print(f"{len(rows)} photos, {len(out)} candidate species")


if __name__ == "__main__":
    main()
