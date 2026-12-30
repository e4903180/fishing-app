#!/usr/bin/env python3
"""Prepare one split of the species study for fishbench: scored/ photos, scored.csv, and
species-old.csv (the candidate list that fetch_open_testset.py used to produce)."""
import argparse
import csv
import os


def read(path):
    with open(path, encoding="utf-8") as f:
        return list(csv.reader(f))


def main():
    ap = argparse.ArgumentParser(description=__doc__)
    ap.add_argument("--data", required=True)
    ap.add_argument("--split", required=True, choices=["tune", "test"])
    ap.add_argument("--limit", type=int, default=0)
    a = ap.parse_args()
    header, *rows = read(os.path.join(a.data, f"{a.split}.csv"))
    rows.sort()
    rows = rows[: a.limit] if a.limit else rows
    out = os.path.join(a.data, "scored")
    os.makedirs(out, exist_ok=True)
    for r in rows:
        os.link(os.path.join(a.data, "photos", r[0]), os.path.join(out, r[0]))
    ch, *cands = read(os.path.join(a.data, "candidates.csv"))
    licensed = ch.index("observations_licensed")
    for name, head, data in (("scored.csv", header, rows), ("species-old.csv", ch[:3], [c[:3] for c in cands if int(c[licensed]) > 0])):
        with open(os.path.join(a.data, name), "w", newline="", encoding="utf-8") as f:
            csv.writer(f).writerows([head, *data])
    print(f"{len(rows)} photos")


if __name__ == "__main__":
    main()
