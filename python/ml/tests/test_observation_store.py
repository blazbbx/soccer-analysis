from dataclasses import fields

import numpy as np

from object_detection.detectors import BallDetection
from object_detection.motion.motion_blob_finder import MotionBlob
from object_detection.observation_store import FrameObservation, ObservationStore


def blob(i):
    return MotionBlob(
        center_x=i,
        center_y=2.0 * i,
        area=10 + i % 7,
        fill=0.5,
        elongation=1.5,
        brightness_difference=20.0,
        saturation=30.0,
        motion_strength=12.0,
        distance_to_large_blob=float(i),
        yolo_confidence=0.25,
        yolo_center_x=i,
        yolo_center_y=2.0 * i,
    )


def observation(i):
    players = np.array([[i, 0, i + 10, 40]], np.float32)
    balls = [
        BallDetection(box=np.array([i, i, i + 4, i + 4], np.float32), confidence=0.5)
    ]
    return FrameObservation(
        frame_index=i,
        player_boxes=players,
        ball_detections=balls,
        motion_blobs=[blob(i), blob(i + 1)],
    )


def test_blob_has_no_size_fields():
    names = {f.name for f in fields(MotionBlob)}
    assert "width" not in names and "height" not in names


def test_store_round_trip(tmp_path):
    store = ObservationStore(tmp_path)
    for i in range(1001):
        store.append(observation(i))
    back = list(store.frames())
    assert [o.frame_index for o in back] == list(range(1001))
    for i in (0, 499, 500, 1000):
        got, want = back[i], observation(i)
        assert np.allclose(got.player_boxes, want.player_boxes)
        assert got.ball_detections[0].confidence == want.ball_detections[0].confidence
        assert got.motion_blobs[1].area == want.motion_blobs[1].area
        assert np.isclose(got.motion_blobs[0].center_x, want.motion_blobs[0].center_x)
