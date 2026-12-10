import math

import numpy as np
import pytest

from object_detection.ball import ball_candidate_scorer as scoring
from object_detection.ball.ball_candidate_scorer import (
    BallCandidateScorer,
    BallConfidenceWeights,
)
from object_detection.ball.scored_ball_candidates import build_ball_candidates
from object_detection.detectors import BallDetection
from object_detection.motion.motion_blob_finder import MotionBlob
from object_detection.observation_store import FrameObservation, ObservationStore

NO_PLAYERS = np.zeros((0, 4), np.float32)
# The pitch fixture maps x 0..1000 px and y 0..500 px onto the 100 x 50 m pitch.


def blob(x, y, yolo=0.0):
    return MotionBlob(
        center_x=x,
        center_y=y,
        area=16,
        fill=0.8,
        elongation=1.2,
        brightness_difference=40.0,
        saturation=20.0,
        motion_strength=30.0,
        distance_to_large_blob=math.inf,
        yolo_confidence=yolo,
        yolo_center_x=x if yolo else math.nan,
        yolo_center_y=y if yolo else math.nan,
    )


def detection(x, y, confidence):
    return BallDetection(
        box=np.array([x - 2, y - 2, x + 2, y + 2], np.float32), confidence=confidence
    )


@pytest.fixture
def candidates_of(tmp_path, pitch):
    def build(blobs=(), detections=()):
        store = ObservationStore(tmp_path)
        store.append(FrameObservation(0, NO_PLAYERS, list(detections), list(blobs)))
        # Every blob scores 0.5 with these weights.
        weights = BallConfidenceWeights(
            scoring.FEATURE_NAMES, (0.0,) * 7, (1.0,) * 7, (0.0,) * 7, 0.0
        )
        scorer = BallCandidateScorer(weights, pitch)
        scorer.fit(store)
        return build_ball_candidates(store, scorer, pitch, frame_width=1000)

    return build


def test_detection_outside_pitch_dropped(candidates_of):
    assert candidates_of(detections=[detection(500, -50, 0.9)]) == {}


def test_blob_outside_pitch_dropped(candidates_of):
    assert candidates_of(blobs=[blob(500, 600)]) == {}


def test_candidate_inside_pitch_kept(candidates_of):
    candidates = candidates_of(detections=[detection(500, 250, 0.9)])
    assert len(candidates[0]) == 1
    assert candidates[0][0].probability == pytest.approx(0.9)


def test_ten_best_per_frame(candidates_of):
    blobs = [blob(50 + 60 * i, 250, yolo=0.01 * i) for i in range(15)]
    candidates = candidates_of(blobs=blobs)[0]
    assert len(candidates) == 10
    probabilities = [c.probability for c in candidates]
    assert probabilities == sorted(probabilities, reverse=True)
    assert candidates[0].probability == pytest.approx(1 - 0.5 * (1 - 0.14))


def test_empty_frame(candidates_of):
    assert candidates_of() == {}
