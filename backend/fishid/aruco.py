"""Find the printed ArUco reference card (ADR-003) and report its corners."""
from dataclasses import dataclass

import cv2
import numpy as np

DICTIONARY = cv2.aruco.DICT_4X4_50
CARD_MARKER_ID = 7
CARD_MARKER_MM = 60.0


@dataclass(frozen=True)
class Reference:
    kind: str           # "aruco" or "ruler"
    points: list        # aruco: x0,y0..x3,y3; ruler: x0,y0,x1,y1 (pixels of the original image)
    mm: float           # aruco: side length; ruler: distance between the two points

    def to_json(self):
        return {"kind": self.kind, "points": [float(p) for p in self.points], "mm": float(self.mm)}


def _detector():
    params = cv2.aruco.DetectorParameters()
    params.cornerRefinementMethod = cv2.aruco.CORNER_REFINE_SUBPIX
    return cv2.aruco.ArucoDetector(cv2.aruco.getPredefinedDictionary(DICTIONARY), params)


def find_card(image_bgr: np.ndarray, marker_id: int = CARD_MARKER_ID, marker_mm: float = CARD_MARKER_MM):
    """Returns the card marker as a Reference, or None if it is not in the photo."""
    gray = cv2.cvtColor(image_bgr, cv2.COLOR_BGR2GRAY) if image_bgr.ndim == 3 else image_bgr
    corners, ids, _ = _detector().detectMarkers(gray)
    if ids is None:
        return None
    for c, i in zip(corners, ids.flatten()):
        if int(i) == marker_id:
            pts = c.reshape(4, 2)
            return Reference("aruco", [float(v) for xy in pts for v in xy], marker_mm)
    return None
