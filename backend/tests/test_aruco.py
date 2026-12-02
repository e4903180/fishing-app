import cv2
import numpy as np

from fishid.aruco import CARD_MARKER_ID, find_card
from fishid.card import mm_to_px, render


def scene_with_card(side_px=240, at=(300, 200)):
    img = np.full((900, 1400, 3), 200, np.uint8)
    card = render(dpi=300)
    # Downscale the rendered card so the marker is side_px wide, then paste it.
    marker_px_300 = mm_to_px(60, 300)
    s = side_px / marker_px_300
    small = cv2.resize(card, None, fx=s, fy=s, interpolation=cv2.INTER_AREA)
    h, w = small.shape
    x, y = at
    img[y:y + h, x:x + w] = cv2.cvtColor(small, cv2.COLOR_GRAY2BGR)
    return img


def test_finds_card_and_side_length():
    ref = find_card(scene_with_card(side_px=240))
    assert ref is not None and ref.kind == "aruco" and ref.mm == 60.0
    pts = np.array(ref.points).reshape(4, 2)
    sides = [np.linalg.norm(pts[i] - pts[(i + 1) % 4]) for i in range(4)]
    assert abs(np.mean(sides) - 240) < 3  # within ~1 %


def test_no_card():
    assert find_card(np.full((480, 640, 3), 128, np.uint8)) is None


def test_card_render_size_at_300dpi():
    img = render(dpi=300)
    assert img.shape[1] >= mm_to_px(100, 300)  # check line fits
    assert mm_to_px(60, 300) == 709


def test_other_marker_id_ignored():
    img = scene_with_card()
    assert find_card(img, marker_id=CARD_MARKER_ID + 1) is None
