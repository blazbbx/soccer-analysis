import cv2
import numpy as np

from object_detection.match_settings import PitchDimensions



class MinimapCalculator:
    """Maps image coordinates onto the pitch, in meters."""

    def __init__(self, source_corners: np.ndarray, pitch: PitchDimensions):
        source = source_corners.astype(np.float32)
        target = np.array(
            [
                [0, 0],
                [pitch.length_in_meters, 0],
                [pitch.length_in_meters, pitch.width_in_meters],
                [0, pitch.width_in_meters],
            ],
            dtype=np.float32,
        )
        self.m = cv2.getPerspectiveTransform(source, target)
        self._length = pitch.length_in_meters
        self._width = pitch.width_in_meters

    def pixels_to_meters(self, points: np.ndarray) -> np.ndarray:
        reshaped_points = points.reshape(-1, 1, 2).astype(np.float32)
        transformed_points = cv2.perspectiveTransform(reshaped_points, self.m)
        return transformed_points.reshape(-1, 2)

    def is_on_pitch(self, image_points: np.ndarray) -> np.ndarray:
        pitch_points = self.pixels_to_meters(np.asarray(image_points, dtype=np.float64))
        tx, ty = pitch_points[:, 0], pitch_points[:, 1]
        return (tx >= 0) & (tx <= self._length) & (ty >= 0) & (ty <= self._width)

    def horizontal_pixels_per_meter_at(self, image_points: np.ndarray) -> np.ndarray:
        pts = np.asarray(image_points, dtype=np.float64).reshape(-1, 2)
        if len(pts) == 0:
            return np.zeros(0, dtype=np.float64)
        mpp = self._meters_per_pixel_step(pts, step=(1.0, 0.0))
        with np.errstate(divide="ignore", invalid="ignore"):
            ppm = 1.0 / mpp
        return np.where(np.isfinite(mpp), ppm, 0.0)

    def _meters_per_pixel_step(
        self, points: np.ndarray, step: tuple[float, float]
    ) -> np.ndarray:
        stepped = points + np.array(step, dtype=np.float64)
        out = cv2.perspectiveTransform(
            np.concatenate([points, stepped]).reshape(-1, 1, 2), self.m
        )
        out = out.reshape(-1, 2)
        start, end = out[: len(points)], out[len(points) :]
        with np.errstate(invalid="ignore"):
            return np.hypot(end[:, 0] - start[:, 0], end[:, 1] - start[:, 1])
