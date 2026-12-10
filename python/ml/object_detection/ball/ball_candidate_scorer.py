import json
import logging
import math
from dataclasses import dataclass
from pathlib import Path

import numpy as np
from object_detection.minimap_calculator import MinimapCalculator
from object_detection.motion.motion_blob_finder import MotionBlob
from object_detection.observation_store import ObservationStore
from sklearn.linear_model import LogisticRegression

logger = logging.getLogger(__name__)

FEATURE_NAMES = (
    "log_size_ratio",
    "fill",
    "elongation",
    "brightness_difference",
    "saturation",
    "motion_strength",
    "log_distance_to_large_blob",
)
BALL_DIAMETER = 0.22  # m
MIN_PX_PER_M = 3.0
MAX_LARGE_BLOB_DISTANCE = 10_000.0

# Over this confidence from ball object detector on a frame, we use the blobs in the frame as training data for logistic regression
ANCHOR_CONFIDENCE = 0.3
# Over this confidence from ball object detector, we use the blobs as training data for logistic regression. (Highest confidence is the positive training data)
POSITIVE_CONFIDENCE = 0.1
# Ignore blobs this close to the any confident candedate to make sure there is no overlapping
NEGATIVE_DISTANCE = 40.0  # px
MAX_TRAINING_EXAMPLES = 50_000
MIN_EXAMPLES_PER_CLASS = 8
L2_PENALTY = 0.01


@dataclass(frozen=True)
class BallConfidenceWeights:
    """Logistic regression scoring a motion blobs by similarity to ball."""

    feature_names: tuple[str, ...]
    feature_means: tuple[float, ...]
    feature_scales: tuple[float, ...]
    weights: tuple[float, ...]
    bias: float

    @classmethod
    def load(cls, path: Path) -> "BallConfidenceWeights":
        content = json.loads(path.read_text(encoding="utf-8"))
        return cls(
            feature_names=tuple(str(s) for s in content["feature_names"]),
            feature_means=tuple(float(v) for v in content["feature_means"]),
            feature_scales=tuple(float(v) for v in content["feature_scales"]),
            weights=tuple(float(v) for v in content["weights"]),
            bias=float(content["bias"]),
        )

    def probabilities(self, features: np.ndarray) -> np.ndarray:
        x = (features - np.array(self.feature_means)) / np.array(self.feature_scales)
        z = x @ np.array(self.weights) + self.bias
        # Clipped so large inputs don't overflow exp.
        return 1.0 / (1.0 + np.exp(-np.clip(z, -500.0, 500.0)))


def load_fallback_weights(venue: str, folder: Path) -> BallConfidenceWeights:
    path = folder / f"ball_confidence_{venue.lower()}.json"
    weights = BallConfidenceWeights.load(path)
    if weights.feature_names != FEATURE_NAMES:
        msg = f"{path} was trained on other features: {weights.feature_names}"
        raise ValueError(msg)
    return weights


def combine_probabilities(blob_probability: float, detector_confidence: float) -> float:
    return 1.0 - (1.0 - blob_probability) * (1.0 - detector_confidence)


def blob_features(blobs: list[MotionBlob], minimap: MinimapCalculator) -> np.ndarray:
    """7 column 2D matrix, in 'FEATURE_NAMES' order."""
    if not blobs:
        return np.zeros((0, len(FEATURE_NAMES)))
    centers = np.array([[b.center_x, b.center_y] for b in blobs])
    px_per_m = np.maximum(minimap.horizontal_pixels_per_meter_at(centers), MIN_PX_PER_M)
    rows = []
    for blob, ppm in zip(blobs, px_per_m, strict=True):
        ball_area = math.pi / 4.0 * (BALL_DIAMETER * ppm) ** 2
        rows.append(
            [
                math.log(max(blob.area, 1) / ball_area),
                blob.fill,
                blob.elongation,
                blob.brightness_difference,
                blob.saturation,
                blob.motion_strength,
                math.log1p(min(blob.distance_to_large_blob, MAX_LARGE_BLOB_DISTANCE)),
            ]
        )
    return np.array(rows)


def label_blobs(
    store: ObservationStore, minimap: MinimapCalculator
) -> tuple[np.ndarray, np.ndarray]:
    """Features and labels (1.0 ball, 0.0 not) of the first training examples."""
    examples: list[MotionBlob] = []
    labels: list[float] = []
    for obs in store.frames():
        confident = [
            d.box for d in obs.ball_detections if d.confidence >= ANCHOR_CONFIDENCE
        ]
        if not confident:
            continue
        centers = np.array(
            [((x1 + x2) / 2.0, (y1 + y2) / 2.0) for x1, y1, x2, y2 in confident]
        )
        anchors = [tuple(c) for c in centers[minimap.is_on_pitch(centers)]]
        if not anchors:
            continue
        balls = [
            b for b in obs.motion_blobs if b.yolo_confidence >= POSITIVE_CONFIDENCE
        ]
        anchors += [(b.center_x, b.center_y) for b in balls]
        not_balls = [
            b
            for b in obs.motion_blobs
            if b.yolo_confidence < POSITIVE_CONFIDENCE
            and all(
                math.hypot(b.center_x - x, b.center_y - y) > NEGATIVE_DISTANCE
                for x, y in anchors
            )
        ]
        examples += balls + not_balls
        labels += [1.0] * len(balls) + [0.0] * len(not_balls)
        if len(examples) >= MAX_TRAINING_EXAMPLES:
            break
    return blob_features(examples, minimap), np.array(labels)


class BallCandidateScorer:
    def __init__(
        self, fallback_weights: BallConfidenceWeights, minimap: MinimapCalculator
    ):
        self._fallback_weights = fallback_weights
        self._minimap = minimap
        self._weights: BallConfidenceWeights | None = None

    def fit(self, store: ObservationStore) -> BallConfidenceWeights:
        features, labels = label_blobs(store, self._minimap)
        n_ball = int(labels.sum())
        n_not_ball = len(labels) - n_ball
        if n_ball < MIN_EXAMPLES_PER_CLASS or n_not_ball < MIN_EXAMPLES_PER_CLASS:
            self._weights = self._fallback_weights
            logger.info(
                f"Ball confidence: only {n_ball} ball / {n_not_ball} not-ball "
                f"blobs, using the stored weights"
            )
            return self._weights

        means = features.mean(axis=0)
        # A feature that never varies (possible on a short clip) would divide by zero.
        scales = features.std(axis=0) + 0.000001
        # scikit-learn adds up the loss of the examples, so the penalty is scaled too.
        model = LogisticRegression(C=1.0 / (L2_PENALTY * len(labels)), max_iter=1000)
        model.fit((features - means) / scales, labels)
        self._weights = BallConfidenceWeights(
            feature_names=FEATURE_NAMES,
            feature_means=tuple(float(v) for v in means),
            feature_scales=tuple(float(v) for v in scales),
            weights=tuple(float(v) for v in model.coef_[0]),
            bias=float(model.intercept_[0]),
        )
        logger.info(
            f"Ball confidence: trained on {n_ball} ball / {n_not_ball} not-ball"
        )
        return self._weights

    def blob_probabilities(self, blobs: list[MotionBlob]) -> np.ndarray:
        """The blob model alone, without the detector's confidence."""
        return self._weights.probabilities(blob_features(blobs, self._minimap))
