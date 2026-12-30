#!/usr/bin/env python3
"""Write the classifier the backend ships, from the settings chosen in analyze_embeddings.CHOSEN.

Output (--out, normally backend/fishid/data):
  north-tw-classifier.npz      one weight vector per species, no photos
  species-north-tw.csv         the matching species list
  REFERENCE_PHOTOS.csv         licence and author of every photo the vectors were averaged from
"""
import argparse
import csv
import os

import numpy as np

from analyze_embeddings import CHOSEN, Study, read_csv


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--data", required=True)
    ap.add_argument("--emb", required=True)
    ap.add_argument("--ref", required=True)
    ap.add_argument("--version", required=True)
    ap.add_argument("--out", required=True)
    a = ap.parse_args()
    st = Study(a.data, a.emb, "tune", a.ref)
    weights, bias, scale = st.classifier(CHOSEN)
    os.makedirs(a.out, exist_ok=True)
    np.savez_compressed(os.path.join(a.out, "north-tw-classifier.npz"), names=st.name, weights=weights.astype(np.float16),
                        bias=bias.astype(np.float32), scale=scale, views=np.array(CHOSEN["views"]), version=a.version)
    with open(os.path.join(a.out, "species-north-tw.csv"), "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["scientific_name", "zh_tw_name", "observations"])
        w.writerows([c["scientific_name"], c["zh_tw_name"], c["observations"]] for c in st.cands)
    keep = [r for r in read_csv(os.path.join(a.ref, "reference.csv")) if not CHOSEN.get("open_only") or r["license"] != "cc-by-nc"]
    with open(os.path.join(a.out, "REFERENCE_PHOTOS.csv"), "w", newline="", encoding="utf-8") as f:
        w = csv.writer(f)
        w.writerow(["species", "license", "attribution", "observation_url"])
        w.writerows([r["species"], r["license"], r["attribution"], r["observation_url"]] for r in keep)
    print(f"{len(st.name)} species, {len(keep)} reference photos, settings {CHOSEN}")


if __name__ == "__main__":
    main()
