import math

import numpy as np

from object_detection.ball import ball_candidate_scorer as scoring
from object_detection.ball.ball_candidate_scorer import (
    BallCandidateScorer,
    BallConfidenceWeights,
    blob_features,
    label_blobs,
)
from object_detection.detectors import BallDetection
from object_detection.motion.motion_blob_finder import MotionBlob
from object_detection.observation_store import FrameObservation, ObservationStore

NO_PLAYERS = np.zeros((0, 4), np.float32)


def blob(x, y, yolo=0.0, area=16):
    return MotionBlob(
        center_x=x,
        center_y=y,
        area=area,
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


def store_of(tmp_path, frames):
    store = ObservationStore(tmp_path)
    for i, blobs in enumerate(frames):
        # A confirmed blob comes with the detection that confirmed it, as in pass 1.
        detections = [
            detection(b.center_x, b.center_y, b.yolo_confidence)
            for b in blobs
            if b.yolo_confidence
        ]
        store.append(FrameObservation(i, NO_PLAYERS, detections, blobs))
    return store


def ten_blobs():
    """One ball blob and nine far from it."""
    return [blob(100, 100, yolo=0.5)] + [blob(300 + 20 * k, 400) for k in range(9)]


def test_labelling_stops_after_cap(tmp_path, pitch, monkeypatch):
    monkeypatch.setattr(scoring, "MAX_TRAINING_EXAMPLES", 95)
    features, labels = label_blobs(
        store_of(tmp_path, [ten_blobs() for _ in range(30)]), pitch
    )
    assert len(labels) == 100  # the frame that crosses the cap is kept whole
    assert labels.sum() == 10
    assert features.shape == (100, len(scoring.FEATURE_NAMES))


def test_negative_needs_distance(tmp_path, pitch):
    frame = [
        blob(100, 100, yolo=0.5),
        blob(130, 100),
        blob(150, 100),
    ]  # 30 px and 50 px away
    _, labels = label_blobs(store_of(tmp_path, [frame]), pitch)
    assert sorted(labels.tolist()) == [0.0, 1.0]


def test_no_negatives_without_anchor(tmp_path, pitch):
    _, labels = label_blobs(
        store_of(tmp_path, [[blob(100, 100), blob(300, 300)]]), pitch
    )
    assert len(labels) == 0


def test_short_video_uses_fallback(tmp_path, pitch):
    fallback = BallConfidenceWeights(
        scoring.FEATURE_NAMES, (0.0,) * 7, (1.0,) * 7, (0.1,) * 7, 0.0
    )
    scorer = BallCandidateScorer(fallback, pitch)
    assert scorer.fit(store_of(tmp_path, [ten_blobs() for _ in range(3)])) is fallback


def test_trains_on_enough_examples(tmp_path, pitch):
    fallback = BallConfidenceWeights(
        scoring.FEATURE_NAMES, (0.0,) * 7, (1.0,) * 7, (0.1,) * 7, 0.0
    )
    frames = [
        [blob(100, 100, yolo=0.5, area=12)]
        + [blob(300 + 20 * k, 400, area=60 + k) for k in range(9)]
        for _ in range(20)
    ]
    scorer = BallCandidateScorer(fallback, pitch)
    assert scorer.fit(store_of(tmp_path, frames)) is not fallback
    p = scorer.blob_probabilities([blob(0, 0, area=12), blob(0, 0, area=65)])
    assert p[0] > p[1]


def test_features_match_columns(pitch):
    row = blob_features([blob(100, 100, area=16)], pitch)[0]
    ball_area = math.pi / 4 * (0.22 * 10) ** 2  # the pitch fixture has 10 px per metre
    expected = [
        math.log(16 / ball_area),
        0.8,
        1.2,
        40.0,
        20.0,
        30.0,
        math.log1p(10_000),
    ]
    assert np.allclose(row, expected)


def test_features_of_no_blobs(pitch):
    assert blob_features([], pitch).shape == (0, 7)


def test_detection_outside_pitch_is_not_an_anchor(tmp_path, pitch):
    outside = BallDetection(
        box=np.array([498, -52, 502, -48], np.float32), confidence=0.9
    )
    store = ObservationStore(tmp_path)
    store.append(
        FrameObservation(0, NO_PLAYERS, [outside], [blob(100, 100), blob(300, 300)])
    )
    _, labels = label_blobs(store, pitch)
    assert len(labels) == 0


def test_frame_without_confident_detection_gives_no_examples(tmp_path, pitch):
    frame = [blob(100, 100, yolo=0.2), blob(300, 300)]  # only a weak sighting
    _, labels = label_blobs(store_of(tmp_path, [frame]), pitch)
    assert len(labels) == 0
