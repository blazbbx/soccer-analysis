import math
from dataclasses import dataclass

import cv2
import numpy as np

# Pixel sizes below are for video of this width and are scaled for other widths.
REFERENCE_FRAME_WIDTH = 2560
DIFFERENCE_THRESHOLD = 25
OPENING_SIZE = 2
MIN_BRIGHTNESS_CONTRAST = 10.0
MIN_AREA = 8.0
MAX_AREA = 400.0
MAX_SIDE = 40.0
MIN_FILL = 0.4
MAX_ELONGATION = 3.5
ISOLATION_DISTANCE = 6.0
# Blobs in the top part of a person box are probably heads and shoulders.
HEAD_AND_SHOULDER_FRACTION = 0.5
HEAD_ZONE_SIDE_MARGIN = 3.0
HEAD_ZONE_TOP_MARGIN = 6.0


@dataclass(frozen=True)
class MotionBlob:
    """A small patch that differs from the background."""

    center_x: float
    center_y: float
    area: int
    fill: float  # area
    elongation: float  # longer side / shorter side
    brightness_difference: float  # frame minus background
    saturation: float
    motion_strength: float
    distance_to_large_blob: float  # inf when there is none
    yolo_confidence: float = 0.0  # 0 = unconfirmed
    yolo_center_x: float = math.nan
    yolo_center_y: float = math.nan

    @property
    def is_confirmed(self) -> bool:
        return self.yolo_confidence > 0.0


def head_and_shoulder_zones(
    player_boxes: np.ndarray, frame_width: int
) -> list[tuple[float, float, float, float]]:
    scale = frame_width / REFERENCE_FRAME_WIDTH
    side = max(1.0, HEAD_ZONE_SIDE_MARGIN * scale)
    top = max(1.0, HEAD_ZONE_TOP_MARGIN * scale)
    return [
        (x1 - side, y1 - top, x2 + side, y1 + HEAD_AND_SHOULDER_FRACTION * (y2 - y1))
        for x1, y1, x2, y2 in player_boxes
    ]


def is_inside_any(
    x: float, y: float, zones: list[tuple[float, float, float, float]]
) -> bool:
    return any(x1 <= x <= x2 and y1 <= y <= y2 for x1, y1, x2, y2 in zones)


class MotionBlobFinder:
    """Finds ball-sized moving blobs away from players and not on heads or shoulders."""

    def __init__(self, frame_width: int):
        scale = frame_width / REFERENCE_FRAME_WIDTH
        self.frame_width = frame_width
        self.min_area = MIN_AREA * scale**2
        self.max_area = MAX_AREA * scale**2
        self.max_side = MAX_SIDE * scale
        self.isolation_distance = max(1.0, ISOLATION_DISTANCE * scale)
        self.open_kernel = np.ones((OPENING_SIZE, OPENING_SIZE), np.uint8)

    def find(
        self,
        frame: np.ndarray,
        previous_frame: np.ndarray,
        next_frame: np.ndarray,
        background: np.ndarray,
        player_boxes: np.ndarray,
    ) -> list[MotionBlob]:
        diff = cv2.absdiff(frame, background).max(axis=2)
        foreground = (diff > DIFFERENCE_THRESHOLD).astype(np.uint8)
        foreground = cv2.morphologyEx(foreground, cv2.MORPH_OPEN, self.open_kernel)

        n, labels, stats, centroids = cv2.connectedComponentsWithStats(
            foreground, connectivity=8
        )
        large = 1 + np.flatnonzero(stats[1:, cv2.CC_STAT_AREA] > self.max_area)
        distance_to_large = self._distance_to_large_blobs(
            np.isin(labels, large).astype(np.uint8)
        )
        head_zones = head_and_shoulder_zones(player_boxes, self.frame_width)

        out: list[MotionBlob] = []
        for label in range(1, n):
            x, y, w, h, area = (int(v) for v in stats[label][:5])
            fill = area / (w * h)
            elongation = max(w, h) / max(1, min(w, h))
            if (
                area < self.min_area
                or area > self.max_area
                or max(w, h) > self.max_side
            ):
                continue
            if fill < MIN_FILL or elongation > MAX_ELONGATION:
                continue
            cx, cy = float(centroids[label][0]), float(centroids[label][1])
            if is_inside_any(cx, cy, head_zones):
                continue

            rows = slice(y, y + h)
            cols = slice(x, x + w)
            mask = labels[rows, cols] == label
            distance = float(distance_to_large[rows, cols][mask].min())
            if distance <= self.isolation_distance:
                continue

            brightness = float(
                frame[rows, cols][mask].mean() - background[rows, cols][mask].mean()
            )
            if abs(brightness) < MIN_BRIGHTNESS_CONTRAST:
                continue

            out.append(
                MotionBlob(
                    center_x=cx,
                    center_y=cy,
                    area=area,
                    fill=fill,
                    elongation=elongation,
                    brightness_difference=brightness,
                    saturation=self._mean_saturation(frame[rows, cols], mask),
                    motion_strength=self._motion_strength(
                        frame[rows, cols],
                        previous_frame[rows, cols],
                        next_frame[rows, cols],
                        mask,
                    ),
                    distance_to_large_blob=distance,
                )
            )
        return out

    @staticmethod
    def _distance_to_large_blobs(mask: np.ndarray) -> np.ndarray:
        if not mask.any():
            return np.full(mask.shape, np.inf, dtype=np.float32)
        return cv2.distanceTransform(1 - mask, cv2.DIST_L2, 3)

    @staticmethod
    def _mean_saturation(patch: np.ndarray, mask: np.ndarray) -> float:
        saturation = cv2.cvtColor(patch, cv2.COLOR_BGR2HSV)[..., 1]
        return float(saturation[mask].mean())

    @staticmethod
    def _motion_strength(
        patch: np.ndarray,
        previous_frame: np.ndarray,
        next_frame: np.ndarray,
        mask: np.ndarray,
    ) -> float:
        to_previous = cv2.absdiff(patch, previous_frame).max(axis=2)
        to_next = cv2.absdiff(patch, next_frame).max(axis=2)
        return float(np.minimum(to_previous, to_next)[mask].mean())
