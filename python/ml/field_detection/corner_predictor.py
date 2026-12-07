"""The four field corners the user starts from in the upload dialog (the user confirms or drags them).

The corners are predicted by the trained court-corner model (YOLOv8-Pose): the defished frame
is centred on the padded model canvas (court_canvas), the model returns four keypoints in canvas pixels, which are mapped back to
frame pixels (they may be negative or beyond the frame, the court is often not fully in it). A corner the model is not confident about
(its keypoint confidence is below `kpt_conf`; the corners beyond the canvas were masked in the training and are learned as not visible)
falls back to the MEAN COURT: the mean position of that corner over the annotated images (ml_models/court_mean_prior.json). If the model
finds no court at all, every corner is the mean court's.

What is and is NOT known about the model (ml_models/court_pose.manifest.json): it has no held-out measurement. Its error on a new
venue is an ESTIMATE from the cross-validation of the same recipe (about 16-17% of the frame diagonal, not distinguishable from the
mean court itself; both roughly halve the 32% of the former inset-rectangle mock). On the two held-out recordings of the product's own
camera (inbound) the cross-validation models gave 21-34%.

The returned order is the one the rest of the pipeline uses: [top-left, top-right, bottom-right, bottom-left]. The model's keypoints are
in the zigzag order of the training labels (P1 top-left, P2 top-right, P3 bottom-left, P4 bottom-right), so the last two are swapped.
"""
import json
import logging
import os
from typing import Protocol

import numpy as np

from field_detection.court_canvas import MARGIN_FRAC, canvas_to_image, margins, pad_to_canvas

logger = logging.getLogger(__name__)

# zigzag (P1 TL, P2 TR, P3 BL, P4 BR) -> clockwise (TL, TR, BR, BL)
ZIGZAG_TO_CLOCKWISE = (0, 1, 3, 2)
CORNER_NAMES_CLOCKWISE = ("top_left", "top_right", "bottom_right", "bottom_left")

# The configuration the model was measured with: NMS IoU and detection limit.
PREDICT_IOU = 0.7
PREDICT_MAX_DET = 20


class CourtModel(Protocol):
    """One court-pose model: the keypoints of the most confident court of a padded canvas, or None if it found none."""

    def predict(self, canvas: np.ndarray) -> tuple[np.ndarray, np.ndarray] | None:
        """(corners (4, 2) in CANVAS pixels in zigzag order, their confidences (4,))."""
        ...


class UltralyticsCourtModel:
    """The trained weights file, run as in the evaluation (the lowest confidence, the most confident court)."""

    def __init__(self, weights_path: str, imgsz: int, conf: float, device: str) -> None:
        # Imported here so the fallback paths (and any environment without the weights) do not pay for it.
        from ultralytics import YOLO

        self.model = YOLO(weights_path)
        self.weights_path = weights_path
        self.imgsz = imgsz
        self.conf = conf
        self.device = device

    def predict(self, canvas: np.ndarray) -> tuple[np.ndarray, np.ndarray] | None:
        result = self.model.predict(
            canvas, imgsz=self.imgsz, conf=self.conf, iou=PREDICT_IOU, max_det=PREDICT_MAX_DET,
            device=self.device, verbose=False,
        )[0]
        if result.boxes is None or result.keypoints is None or len(result.boxes) == 0:
            return None
        best = int(result.boxes.conf.argmax())
        conf = result.keypoints.conf
        keypoint_conf = np.ones(4) if conf is None else conf[best].cpu().numpy()
        return result.keypoints.xy[best].cpu().numpy(), keypoint_conf


class MeanCourtPrior:
    """The mean court: each corner's mean position over the annotated images, normalised to the padded canvas."""

    def __init__(self, canvas_normalised: np.ndarray, margin_frac: float = MARGIN_FRAC) -> None:
        points = np.asarray(canvas_normalised, dtype=np.float64)
        if points.shape != (4, 2) or not np.isfinite(points).all():
            raise ValueError("the mean court needs four finite (x, y) corners")
        if margin_frac != MARGIN_FRAC:
            msg = f"the mean court was built for margin {margin_frac}, court_canvas.MARGIN_FRAC is {MARGIN_FRAC}"
            raise ValueError(msg)
        self.canvas_normalised = points

    @classmethod
    def load(cls, path: str) -> "MeanCourtPrior":
        with open(path, encoding="utf-8") as f:
            data = json.load(f)
        return cls(np.array(data["canvas_normalised"]), data["canvas_margin_frac"])

    def corners_in_frame(self, width: int, height: int) -> np.ndarray:
        """(4, 2) frame pixels, zigzag order (may lie outside the frame)."""
        margin_x, margin_y = margins(width, height)
        canvas = np.array([width + 2 * margin_x, height + 2 * margin_y], dtype=np.float64)
        return self.canvas_normalised * canvas - np.array([margin_x, margin_y], dtype=np.float64)


class MockCornerPredictor:
    """The former predictor of the program: a rectangle inset by 30 px from the frame edges, the same for every image (a mock; its
    corner error measured 31.8% of the frame diagonal on the annotated images). Kept as the last resort if even the mean court is
    missing."""

    def predict_corners(self, image: np.ndarray) -> list[tuple[int, int]]:
        """Returns 4 corners of the field given in pixels."""
        height, width = image.shape[:2]
        edge_size = 30

        top_left = (edge_size, edge_size)
        top_right = (width - edge_size, edge_size)
        bottom_right = (width - edge_size, height - edge_size)
        bottom_left = (edge_size, height - edge_size)

        return [top_left, top_right, bottom_right, bottom_left]


class CornerPredictor:
    """The model's corners with the mean court as the fallback. `model=None` (no weights) = the mean court alone."""

    def __init__(self, model: CourtModel | None, prior: MeanCourtPrior, kpt_conf: float) -> None:
        self.model = model
        self.prior = prior
        self.kpt_conf = kpt_conf
        # Where each corner of the LAST prediction came from, in the returned order: "model" or "mean_court" (for the log and the tests).
        self.last_sources: list[str] = []

    def predict_corners(self, image: np.ndarray) -> list[tuple[int, int]]:
        """Returns the 4 corners [top-left, top-right, bottom-right, bottom-left] in pixels of `image` (the defished frame); they may lie
        outside it."""
        height, width = image.shape[:2]
        corners = self.prior.corners_in_frame(width, height)  # zigzag, frame pixels
        sources = ["mean_court"] * 4
        prediction = None if self.model is None else self.model.predict(pad_to_canvas(image))
        if prediction is not None:
            canvas_xy, confidence = prediction
            frame_xy = canvas_to_image(np.asarray(canvas_xy), width, height)
            for i in range(4):
                if confidence[i] >= self.kpt_conf:
                    corners[i] = frame_xy[i]
                    sources[i] = "model"
        order = list(ZIGZAG_TO_CLOCKWISE)
        self.last_sources = [sources[i] for i in order]
        result = [(round(float(x)), round(float(y))) for x, y in corners[order]]
        logger.info(
            "[*] Court corners (top-left, top-right, bottom-right, bottom-left): %s; from: %s",
            result, ", ".join(f"{n}={s}" for n, s in zip(CORNER_NAMES_CLOCKWISE, self.last_sources, strict=True)),
        )
        return result


def load_corner_predictor() -> CornerPredictor | MockCornerPredictor:
    """The model and the mean court from the paths of the config. Missing weights: the mean court alone (loud warning); missing mean
    court as well: the old inset-rectangle mock (loud warning). The worker keeps running either way."""
    from config import config

    if not os.path.isfile(config.COURT_MEAN_PRIOR_PATH):
        logger.warning(
            "[!] No mean court at %s: using the MOCK corner predictor (an inset rectangle, not a detection).",
            config.COURT_MEAN_PRIOR_PATH,
        )
        return MockCornerPredictor()
    prior = MeanCourtPrior.load(config.COURT_MEAN_PRIOR_PATH)
    if not os.path.isfile(config.COURT_POSE_MODEL_PATH):
        logger.warning(
            "[!] No court-pose weights at %s: the corners are the MEAN COURT alone, not a detection.", config.COURT_POSE_MODEL_PATH,
        )
        return CornerPredictor(None, prior, config.COURT_POSE_KPT_CONF)
    logger.info("[*] Court pose model: %s", config.COURT_POSE_MODEL_PATH)
    model = UltralyticsCourtModel(
        weights_path=config.COURT_POSE_MODEL_PATH,
        imgsz=config.COURT_POSE_IMGSZ,
        conf=config.COURT_POSE_CONF,
        device=config.COURT_POSE_DEVICE,
    )
    return CornerPredictor(model, prior, config.COURT_POSE_KPT_CONF)
