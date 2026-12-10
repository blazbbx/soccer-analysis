import logging
from pathlib import Path

from config import config
from object_detection.ball.ball_candidate_scorer import (
    BallConfidenceWeights,
    load_fallback_weights,
)
from object_detection.detectors import BallDetector, PlayerDetector
from object_detection.match_settings import VENUES
from ultralytics import YOLO

logger = logging.getLogger(__name__)


class ModelRegistry:
    """Loads every model and weight file when the worker starts."""

    def __init__(self) -> None:
        soccana = self._load_yolo("soccana", config.SOCCANA_MODEL_PATH)
        yolo11m = self._load_yolo("yolo11m", config.YOLO11M_MODEL_PATH)
        ball_model = self._load_yolo("ball11n", config.BALL_MODEL_PATH)

        # The indoor COCO model has no referee class.
        self._player_detectors = {
            "OUTDOOR": PlayerDetector(
                soccana,
                input_size=None,
                referee_class_name="Referee",
                player_class_name="Player",
            ),
            "INDOOR": PlayerDetector(
                yolo11m,
                input_size=config.INDOOR_PLAYER_INPUT_SIZE,
                referee_class_name=None,
                player_class_name="person",
            ),
        }
        self._ball_detector = BallDetector(ball_model)

        folder = Path(config.BALL_CONFIDENCE_WEIGHTS_FOLDER)
        self._ball_weights: dict[str, BallConfidenceWeights] = {
            venue: load_fallback_weights(venue, folder) for venue in VENUES
        }
        logger.info(f"Loaded the fallback ball-confidence weights from {folder}")

    def player_detector_for(self, venue: str) -> PlayerDetector:
        return self._player_detectors[venue]

    def ball_detector(self) -> BallDetector:
        return self._ball_detector

    def ball_fallback_weights_for(self, venue: str) -> BallConfidenceWeights:
        return self._ball_weights[venue]

    @staticmethod
    def _load_yolo(name: str, weights_path: str) -> YOLO:
        path = Path(weights_path)
        if not path.is_file():
            msg = f"Weight file for {name} not found: {path.resolve()}"
            raise FileNotFoundError(msg)
        logger.info(f"Loading {name} from {path}")
        return YOLO(str(path))
