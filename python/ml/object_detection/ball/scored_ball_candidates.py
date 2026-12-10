import math
from dataclasses import dataclass

import numpy as np
from config import config
from object_detection.ball.ball_candidate_scorer import (
    BallCandidateScorer,
    combine_probabilities,
)
from object_detection.ball.ball_merge import ball_merge_distance
from object_detection.minimap_calculator import MinimapCalculator
from object_detection.motion.motion_blob_finder import (
    head_and_shoulder_zones,
    is_inside_any,
)
from object_detection.observation_store import FrameObservation, ObservationStore

MIN_PROBABILITY = 0.01
TRUSTED_CONFIDENCE = 0.3


@dataclass(frozen=True, slots=True)
class ScoredBallCandidate:
    x: float
    y: float
    probability: float


def build_ball_candidates(
    store: ObservationStore,
    scorer: BallCandidateScorer,
    minimap: MinimapCalculator,
    frame_width: int,
) -> dict[int, list[ScoredBallCandidate]]:
    merge_distance = ball_merge_distance(frame_width)
    candidates = {}
    for obs in store.frames():
        in_frame = _frame_candidates(obs, scorer, merge_distance, frame_width)
        if in_frame:
            on_pitch = minimap.is_on_pitch(np.array([[c.x, c.y] for c in in_frame]))
            in_frame = [
                c for c, inside in zip(in_frame, on_pitch, strict=True) if inside
            ]
        if in_frame:
            in_frame.sort(key=lambda c: c.probability, reverse=True)
            candidates[obs.frame_index] = in_frame[
                : config.BALL_PATH_CANDIDATES_PER_FRAME
            ]
    return candidates


def _frame_candidates(
    obs: FrameObservation,
    scorer: BallCandidateScorer,
    merge_distance: float,
    frame_width: int,
) -> list[ScoredBallCandidate]:
    candidates = []
    taken = []
    blob_probabilities = scorer.blob_probabilities(obs.motion_blobs)
    for blob, p in zip(obs.motion_blobs, blob_probabilities, strict=True):
        taken.append((blob.center_x, blob.center_y))
        probability = combine_probabilities(float(p), blob.yolo_confidence)
        if probability < MIN_PROBABILITY:
            continue
        if blob.is_confirmed:
            candidates.append(
                ScoredBallCandidate(blob.yolo_center_x, blob.yolo_center_y, probability)
            )
        else:
            candidates.append(
                ScoredBallCandidate(blob.center_x, blob.center_y, probability)
            )

    heads = head_and_shoulder_zones(obs.player_boxes, frame_width)
    # Strongest first, so a weaker repeat of the same ball merges into it.
    for detection in sorted(
        obs.ball_detections, key=lambda d: d.confidence, reverse=True
    ):
        x1, y1, x2, y2 = (float(v) for v in detection.box)
        x, y = (x1 + x2) / 2.0, (y1 + y2) / 2.0
        if detection.confidence < TRUSTED_CONFIDENCE and is_inside_any(x, y, heads):
            continue
        if any(math.hypot(x - px, y - py) <= merge_distance for px, py in taken):
            continue
        taken.append((x, y))
        if detection.confidence >= MIN_PROBABILITY:
            candidates.append(ScoredBallCandidate(x, y, float(detection.confidence)))
    return candidates
