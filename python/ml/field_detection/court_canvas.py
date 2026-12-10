"""Padded-canvas geometry of the court-corner model.

The model sees the defished frame centred on a larger canvas, so a court corner
that lies outside the frame still has a place in its output space (ultralytics
rejects pose labels outside [0, 1]).
Predictions are mapped back to frame pixels afterwards; there they may be
negative or larger than the frame, which is what MinimapCalculator accepts.
"""
import cv2
import numpy as np

# MODEL canvas: every side of the frame grows by this fraction of the frame size (left/right:
# of the width, top/bottom: of the height), so the canvas is 1 + 2 * 0.5 = 2x the frame. The
# model must be given exactly this canvas in production as well as in training, and it stays
# left-right symmetric because the training flips horizontally. The corner preview of the
# frontend must let the user place a corner at least this far (CORNER_MARGIN_FRAC in
# frontend/src/pages/matches/Upload/viewport.ts), so the model never predicts an unreachable corner.
MARGIN_FRAC = 0.5

# ANNOTATION canvas: the padded PNGs of court_corner_dataset_v3 on which the corners were drawn in
# CVAT. Frozen (index.csv records the margin per image). The labels are stored relative to the
# frame, so this canvas and the model canvas are independent of each other.
ANNOTATION_MARGIN_FRAC = 0.25

# Letterbox gray of ultralytics. The defish leaves black voids at the frame
# edge, and the margin should not look like those.
PAD_COLOR = (114, 114, 114)


def margins(width: int, height: int, frac: float = MARGIN_FRAC) -> tuple[int, int]:
    """Margin in pixels on the left/right and on the top/bottom."""
    return round(width * frac), round(height * frac)


def pad_to_canvas(image: np.ndarray, frac: float = MARGIN_FRAC) -> np.ndarray:
    """Centres the frame on the canvas and fills the margin with PAD_COLOR."""
    height, width = image.shape[:2]
    margin_x, margin_y = margins(width, height, frac)
    return cv2.copyMakeBorder(
        image, margin_y, margin_y, margin_x, margin_x, cv2.BORDER_CONSTANT, value=PAD_COLOR,
    )


def image_to_canvas(points: np.ndarray, width: int, height: int, frac: float = MARGIN_FRAC) -> np.ndarray:
    """Frame pixel coordinates (may lie outside the frame) -> canvas pixel coordinates."""
    offset = np.array(margins(width, height, frac), dtype=np.float32)
    return np.asarray(points, dtype=np.float32) + offset


def canvas_to_image(points: np.ndarray, width: int, height: int, frac: float = MARGIN_FRAC) -> np.ndarray:
    """Canvas pixel coordinates -> frame pixel coordinates (may lie outside the frame)."""
    offset = np.array(margins(width, height, frac), dtype=np.float32)
    return np.asarray(points, dtype=np.float32) - offset
