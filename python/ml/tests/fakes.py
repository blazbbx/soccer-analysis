"""Stand-ins for the models, the object store and the message broker."""

import shutil
from pathlib import Path

import cv2
import numpy as np

from config import config
from object_detection.ball.ball_candidate_scorer import (
    BallConfidenceWeights,
    load_fallback_weights,
)
from object_detection.detectors import BallDetection, PlayerDetections

FIELD_BGR = (40, 140, 40)
BALL_BGR = (255, 255, 255)
BALL_RADIUS_PX = 5


def write_rolling_ball_video(
    path: Path,
    width: int = 640,
    height: int = 360,
    fps: float = 25.0,
    seconds: float = 3.0,
) -> Path:
    """A green pitch with a white ball rolling left to right across the middle."""
    writer = cv2.VideoWriter(
        str(path), cv2.VideoWriter_fourcc(*"mp4v"), fps, (width, height)
    )
    frames = round(fps * seconds)
    for i in range(frames):
        frame = np.full((height, width, 3), FIELD_BGR, dtype=np.uint8)
        x = int(40 + (width - 80) * i / max(frames - 1, 1))
        cv2.circle(frame, (x, height // 2), BALL_RADIUS_PX, BALL_BGR, -1)
        writer.write(frame)
    writer.release()
    return path


class NoPlayers:
    def detect(self, frame: np.ndarray) -> PlayerDetections:
        return PlayerDetections(
            boxes=np.zeros((0, 4), dtype=np.float32),
            confidences=np.zeros(0, dtype=np.float32),
            is_referee=np.zeros(0, dtype=bool),
        )


class WhiteBallDetector:
    """Finds the white ball of the synthetic video, the way the model would."""

    def __init__(self, confidence: float = 0.9) -> None:
        self.confidence = confidence

    def detect(self, frame: np.ndarray) -> list[BallDetection]:
        ys, xs = np.nonzero(frame.min(axis=2) > 200)
        if len(xs) == 0:
            return []
        cx, cy = xs.mean(), ys.mean()
        r = BALL_RADIUS_PX
        box = np.array([cx - r, cy - r, cx + r, cy + r], dtype=np.float32)
        return [BallDetection(box=box, confidence=self.confidence)]


class FakeModelRegistry:
    """The real registry's interface with fake detectors and the stored weights."""

    def __init__(self, player_detector=None, ball_detector=None) -> None:
        self._player_detector = player_detector or NoPlayers()
        self._ball_detector = ball_detector or WhiteBallDetector()

    def player_detector_for(self, venue: str):
        return self._player_detector

    def ball_detector(self):
        return self._ball_detector

    def ball_fallback_weights_for(self, venue: str) -> BallConfidenceWeights:
        return load_fallback_weights(venue, Path(config.BALL_CONFIDENCE_WEIGHTS_FOLDER))


class FakeMinio:
    """Serves one local file as the uploaded video and keeps what is uploaded."""

    def __init__(self, video: Path) -> None:
        self.video = video
        self.downloaded_to: list[str] = []
        self.uploaded: dict[str, str] = {}

    def download_file(self, bucket: str, key: str, out_path: str) -> None:
        shutil.copyfile(self.video, out_path)
        self.downloaded_to.append(out_path)

    def upload_json(self, bucket_name: str, object_name: str, data: str) -> str:
        self.uploaded[object_name] = data
        return f"http://minio/{bucket_name}/{object_name}"


class FakeRabbit:
    def __init__(self) -> None:
        self.published: list[dict] = []

    def publish_from_worker(
        self, exchange: str, routing_key: str, message: dict
    ) -> None:
        self.published.append(
            {"exchange": exchange, "routing_key": routing_key, "message": message}
        )
