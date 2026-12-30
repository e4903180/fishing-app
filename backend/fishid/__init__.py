"""Recognition backend for fishing-app (ADR-001). Serves POST /analyze."""

__version__ = "0.1.0"

import os

# Refuse absurd image dimensions (decompression bombs). Must be set before cv2 is imported.
# 2^28 = 268 megapixels, above the 200-megapixel sensors in current phones.
os.environ.setdefault("OPENCV_IO_MAX_IMAGE_PIXELS", str(2 ** 28))
