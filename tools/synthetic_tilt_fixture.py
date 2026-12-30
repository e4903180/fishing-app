#!/usr/bin/env python3
"""Synthetic fixture for the reference-card tilt check (docs/benchmarks/2026-12-30-marker-skew.md).

Renders the reference card tilted 0-50 degrees around different axes, runs the real ArUco detector
on it, and places a fish of known size (300 mm, 270 g) on the same plane. Orthographic projection,
no lens or perspective effects: a geometry check only, it does not replace real photos (ADR-005).

    python tools/synthetic_tilt_fixture.py --out /tmp/tilt
    fishbench run --photos /tmp/tilt/photos --fixture /tmp/tilt/fixture.jsonl \\
        --length-weight /tmp/tilt/length-weight.csv --out /tmp/tilt/run.jsonl
    fishbench report --truth /tmp/tilt/truth.csv --results /tmp/tilt/run.jsonl
"""
import argparse
import json
import math
import os
import sys

import cv2
import numpy as np

sys.path.insert(0, os.path.join(os.path.dirname(os.path.dirname(os.path.abspath(__file__))), "backend"))
from fishid.aruco import CARD_MARKER_MM, find_card  # noqa: E402
from fishid.card import mm_to_px, render  # noqa: E402

DPI = 300
WIDTH, HEIGHT, MARKER_PX = 2000, 1500, 240
FISH_MM, FISH_G = 300, 270


def rotation(deg):
    r = math.radians(deg)
    return np.array([[math.cos(r), -math.sin(r)], [math.sin(r), math.cos(r)]])


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--out", required=True)
    out = ap.parse_args().out
    os.makedirs(os.path.join(out, "photos"), exist_ok=True)

    card = render(DPI)
    side, margin = mm_to_px(CARD_MARKER_MM, DPI), mm_to_px(10, DPI)
    marker_center = np.array([(card.shape[1] - side) // 2 + side / 2 - 0.5, margin + side / 2 - 0.5])
    image_center = np.array([WIDTH / 2, HEIGHT / 2])
    count = 0
    with open(os.path.join(out, "fixture.jsonl"), "w") as fixture, open(os.path.join(out, "truth.csv"), "w") as truth:
        truth.write("photo,species,length_mm,weight_g\n")
        for tilt in range(0, 60, 10):
            for axis in range(0, 90, 15):
                plane = rotation(axis) @ np.diag([1, math.cos(math.radians(tilt))]) @ rotation(-axis)
                a = plane * (MARKER_PX / side)
                offset = image_center - a @ marker_center
                img = cv2.warpAffine(card, np.hstack([a, offset[:, None]]), (WIDTH, HEIGHT),
                                     flags=cv2.INTER_AREA, borderValue=170)
                ref = find_card(cv2.cvtColor(img, cv2.COLOR_GRAY2BGR))
                for angle in (0, 45, 90, 135):
                    half = plane @ rotation(angle) @ np.array([1, 0]) * FISH_MM * (MARKER_PX / CARD_MARKER_MM) / 2
                    snout, tail = image_center - half, image_center + half
                    name = f"tilt{tilt}-axis{axis}-fish{angle}.jpg"
                    # fishbench only needs the file name when it replays a fixture.
                    open(os.path.join(out, "photos", name), "w").close()
                    fixture.write(json.dumps({"photo": name, "response": {
                        "rankings": {"synthetic": [{"scientificName": "Testus fishus", "score": 1.0}]},
                        "fishEndpoints": {"snoutX": snout[0], "snoutY": snout[1], "tailX": tail[0], "tailY": tail[1]},
                        "reference": ref.to_json() if ref else None,
                    }}) + "\n")
                    truth.write(f"{name},Testus fishus,{FISH_MM},{FISH_G}\n")
                    count += 1
    with open(os.path.join(out, "length-weight.csv"), "w") as f:
        f.write("scientific_name,a,b,length_type,source\nTestus fishus,0.01,3.0,TL,synthetic\n")
    print(f"{count} synthetic photos in {out}")


if __name__ == "__main__":
    main()
