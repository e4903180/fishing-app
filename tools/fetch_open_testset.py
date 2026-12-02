#!/usr/bin/env python3
"""Build an open-licensed quick-check test set of fish photos from northern Taiwan.

Source: iNaturalist research-grade observations of ray-finned fish (Actinopterygii)
inside a bounding box around northern Taiwan, photos licensed CC0 / CC BY / CC BY-NC
only. Writes, under --out:

  photos/<obs-id>.jpg      one photo per observation
  truth.csv                photo,species,length_mm,weight_g   (no length/weight: species only)
  ATTRIBUTION.csv          photo,license,attribution,observation_url,photo_url
  species-north-tw.txt     "Genus species" for every species seen in the box, most observed first
  species-north-tw.csv     scientific_name,zh_tw_name,observations

These are a quick check only (ADR-005): final decisions use tony's own photos.
Uses only the standard library. Be polite to the API: about 1 request per second.
"""
import argparse
import csv
import json
import os
import sys
import time
import urllib.parse
import urllib.request

API = "https://api.inaturalist.org/v1"
NORTH_TW = dict(swlat=24.6, swlng=121.0, nelat=25.4, nelng=122.1)
LICENSES = "cc0,cc-by,cc-by-nc"
USER_AGENT = "fishing-app-testset/0.1 (open-source research tool)"


def get(path, **params):
    url = f"{API}/{path}?{urllib.parse.urlencode(params)}"
    req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    for attempt in range(4):
        try:
            with urllib.request.urlopen(req, timeout=60) as r:
                time.sleep(1.0)
                return json.load(r)
        except Exception as e:  # noqa: BLE001 - retry any network error
            if attempt == 3:
                raise
            print(f"retry {attempt + 1} after {e}", file=sys.stderr)
            time.sleep(5 * (attempt + 1))


def base_filters():
    return dict(
        quality_grade="research",
        taxon_id=47178,  # Actinopterygii
        rank="species",
        photo_license=LICENSES,
        locale="zh-TW",
        **NORTH_TW,
    )


def species_counts(max_species):
    out, page = [], 1
    while len(out) < max_species:
        data = get("observations/species_counts", per_page=500, page=page, **base_filters())
        results = data.get("results", [])
        if not results:
            break
        for r in results:
            t = r["taxon"]
            out.append((t["name"], t.get("preferred_common_name") or "", r["count"], t["id"]))
        page += 1
    return out[:max_species]


def photos_for(taxon_id, per_species):
    data = get("observations", taxon_id=taxon_id, per_page=per_species, order_by="votes",
               **{k: v for k, v in base_filters().items() if k != "taxon_id"})
    for obs in data.get("results", []):
        for p in obs.get("photos", []):
            if p.get("license_code") in ("cc0", "cc-by", "cc-by-nc") and p.get("url"):
                yield obs, p
                break


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--out", required=True)
    ap.add_argument("--species", type=int, default=40, help="most-observed species to include")
    ap.add_argument("--per-species", type=int, default=5)
    ap.add_argument("--size", default="medium", choices=["small", "medium", "large"])
    a = ap.parse_args()

    os.makedirs(os.path.join(a.out, "photos"), exist_ok=True)
    all_species = species_counts(2000)
    with open(os.path.join(a.out, "species-north-tw.txt"), "w", encoding="utf-8") as f:
        f.write("# iNaturalist research-grade fish species, northern Taiwan box, most observed first\n")
        f.writelines(f"{name}\n" for name, _, _, _ in all_species)
    with open(os.path.join(a.out, "species-north-tw.csv"), "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["scientific_name", "zh_tw_name", "observations"])
        w.writerows((n, zh, c) for n, zh, c, _ in all_species)
    print(f"{len(all_species)} species in the box")

    truth_path = os.path.join(a.out, "truth.csv")
    attr_path = os.path.join(a.out, "ATTRIBUTION.csv")
    done = set()
    if os.path.exists(attr_path):  # resumable
        with open(attr_path, encoding="utf-8") as f:
            done = {row["photo"] for row in csv.DictReader(f)}
    new_files = not done
    with open(truth_path, "a", newline="", encoding="utf-8") as tf, open(attr_path, "a", newline="", encoding="utf-8") as af:
        tw, aw = csv.writer(tf), csv.writer(af)
        if new_files:
            tw.writerow(["photo", "species", "length_mm", "weight_g"])
            aw.writerow(["photo", "license", "attribution", "observation_url", "photo_url"])
        for name, _, _, taxon_id in all_species[: a.species]:
            for obs, p in photos_for(taxon_id, a.per_species):
                fname = f"{obs['id']}.jpg"
                if fname in done:
                    continue
                url = p["url"].replace("/square.", f"/{a.size}.")
                req = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
                try:
                    with urllib.request.urlopen(req, timeout=60) as r, open(os.path.join(a.out, "photos", fname), "wb") as img:
                        img.write(r.read())
                except Exception as e:  # noqa: BLE001
                    print(f"skip {fname}: {e}", file=sys.stderr)
                    continue
                tw.writerow([fname, name, "", ""])
                aw.writerow([fname, p["license_code"], p.get("attribution", ""), obs.get("uri", ""), url])
                tf.flush(); af.flush()
                done.add(fname)
                time.sleep(0.5)
            print(f"{name}: total {len(done)} photos")
    print(f"done: {len(done)} photos in {a.out}")


if __name__ == "__main__":
    main()
