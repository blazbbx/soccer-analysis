import cv2
import numpy as np

from object_detection.match_settings import PitchDimensions


class MinimapCalculator:
    """Maps image coordinates onto the pitch, in metres."""

    def __init__(self, source_corners: np.ndarray, pitch: PitchDimensions):
        """
        Args:
            source_corners: the coordinates of the 4 pitch corners on the image
                (starting from top-left, clockwise. Can be out of bounds).
            pitch: the real pitch size; the corners are mapped to
                (0, 0), (length, 0), (length, width), (0, width) metres.
        """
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

    def transform_points(self, points: np.ndarray) -> np.ndarray:
        reshaped_points = points.reshape(-1, 1, 2).astype(np.float32)
        transformed_points = cv2.perspectiveTransform(reshaped_points, self.m)
        return transformed_points.reshape(-1, 2)
