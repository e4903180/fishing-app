"""Generate the printable reference card: an ArUco marker of exactly CARD_MARKER_MM at the given DPI.

    python -m fishid.card --out card.png      # print at 100 % (no "fit to page")

A 100 mm check line is drawn under the marker: measure it after printing.
"""
import argparse

import cv2
import numpy as np

from .aruco import CARD_MARKER_ID, CARD_MARKER_MM, DICTIONARY


def mm_to_px(mm: float, dpi: int) -> int:
    return int(round(mm / 25.4 * dpi))


def render(dpi: int = 300, marker_id: int = CARD_MARKER_ID, marker_mm: float = CARD_MARKER_MM) -> np.ndarray:
    side = mm_to_px(marker_mm, dpi)
    margin = mm_to_px(10, dpi)
    line = mm_to_px(100, dpi)
    width = max(side, line) + 2 * margin
    height = side + 3 * margin + mm_to_px(12, dpi)
    img = np.full((height, width), 255, np.uint8)
    marker = cv2.aruco.generateImageMarker(cv2.aruco.getPredefinedDictionary(DICTIONARY), marker_id, side)
    x0 = (width - side) // 2
    img[margin:margin + side, x0:x0 + side] = marker
    y = margin * 2 + side
    cv2.line(img, (margin, y), (margin + line, y), 0, max(1, dpi // 150))
    for x in (margin, margin + line):
        cv2.line(img, (x, y - margin // 3), (x, y + margin // 3), 0, max(1, dpi // 150))
    font_scale = dpi / 300
    cv2.putText(img, f"100 mm check line | marker {marker_mm:g} mm | id {marker_id} | print at 100%",
                (margin, y + margin), cv2.FONT_HERSHEY_SIMPLEX, 0.6 * font_scale, 0, max(1, dpi // 300))
    return img


def main():
    ap = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    ap.add_argument("--out", default="reference-card.png")
    ap.add_argument("--dpi", type=int, default=300)
    a = ap.parse_args()
    img = render(a.dpi)
    # Store DPI so printers keep the physical size.
    ok, buf = cv2.imencode(".png", img)
    assert ok
    with open(a.out, "wb") as f:
        f.write(_with_dpi(buf.tobytes(), a.dpi))
    print(f"wrote {a.out} ({img.shape[1]}x{img.shape[0]} px at {a.dpi} dpi)")


def _with_dpi(png: bytes, dpi: int) -> bytes:
    """Insert a pHYs chunk so the PNG carries its physical resolution."""
    import struct
    import zlib

    ppm = int(round(dpi / 0.0254))
    data = struct.pack(">IIB", ppm, ppm, 1)
    chunk = struct.pack(">I", len(data)) + b"pHYs" + data + struct.pack(">I", zlib.crc32(b"pHYs" + data) & 0xFFFFFFFF)
    ihdr_end = 8 + 4 + 4 + 13 + 4  # signature + IHDR chunk
    return png[:ihdr_end] + chunk + png[ihdr_end:]


if __name__ == "__main__":
    main()
