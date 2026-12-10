import math
from dataclasses import replace

from object_detection.detectors import BallDetection
from object_detection.motion.motion_blob_finder import REFERENCE_FRAME_WIDTH, MotionBlob

MERGE_DISTANCE = 10.0  # pixels at the reference frame width


def ball_merge_distance(frame_width: int) -> float:
    return MERGE_DISTANCE * frame_width / REFERENCE_FRAME_WIDTH


def merge_ball_detections(
    blobs: list[MotionBlob], detections: list[BallDetection], merge_distance: float
) -> list[MotionBlob]:
    """Marks the blobs the ball detector also saw as confirmed."""
    out = list(blobs)
    if not out:
        return out
    for detection in detections:
        x1, y1, x2, y2 = (float(v) for v in detection.box)
        cx, cy = (x1 + x2) / 2, (y1 + y2) / 2
        i = min(
            range(len(out)),
            key=lambda j: math.hypot(out[j].center_x - cx, out[j].center_y - cy),
        )
        blob = out[i]
        distance = math.hypot(blob.center_x - cx, blob.center_y - cy)
        if distance > merge_distance or detection.confidence <= blob.yolo_confidence:
            continue
        out[i] = replace(
            blob,
            yolo_confidence=float(detection.confidence),
            yolo_center_x=cx,
            yolo_center_y=cy,
        )
    return out
