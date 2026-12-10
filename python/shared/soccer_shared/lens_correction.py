import logging
from abc import ABC, abstractmethod

import cv2
import numpy as np

logger = logging.getLogger(__name__)

# Values the system used before lens correction became configurable per match.
LEGACY_FISHEYE_COEFFICIENTS = (0.12, -0.04, 0.08, -0.10)
LEGACY_ZOOM = 0.75

# The lens coefficients are calibrated on 16:9 footage; other aspect ratios
# make the camera-matrix convention (focal length = width / 2) inaccurate.
CALIBRATION_ASPECT_RATIO = 16 / 9
ASPECT_RATIO_TOLERANCE = 0.02

# cv2.undistortPoints inverts the radial model iteratively and stops after only
# 5 iterations by default, which leaves errors of about 1 px near the image edges;
# the Python binding only accepts custom criteria through undistortPointsIter.
UNDISTORT_POINTS_CRITERIA = (
    cv2.TERM_CRITERIA_COUNT + cv2.TERM_CRITERIA_EPS,
    100,
    1e-10,
)

# cv2.fisheye.undistortPoints writes -1e6 for points it cannot invert.
FAILED_INVERSION_LIMIT = 1e5
# 40 halvings narrow the search interval far below a micro-pixel.
CLAMP_BISECTION_STEPS = 40


class LensCorrection(ABC):
    """Converts between the raw camera image and the lens-corrected image.

    Usage: call `prepare_for_frame_size` once per video, then use
    `correct_frame` for images and the point/box methods for coordinates.
    """

    def __init__(self) -> None:
        self.frame_width: int | None = None
        self.frame_height: int | None = None

    @staticmethod
    def from_message(payload: dict | None) -> "LensCorrection":
        """Build the lens correction described by a queue message payload.

        `None` means the match predates per-match lens settings.
        """
        if payload is None:
            return FisheyeLensCorrection(list(LEGACY_FISHEYE_COEFFICIENTS), LEGACY_ZOOM)

        model = payload.get("model")
        if model == "NONE":
            return NoLensCorrection()
        if model == "FISHEYE":
            return FisheyeLensCorrection(payload["coefficients"], payload["zoom"])
        if model == "RADIAL":
            return RadialLensCorrection(payload["coefficients"], payload["zoom"])
        raise ValueError(f"Unknown lens correction model: {model!r}")

    def prepare_for_frame_size(self, width: int, height: int) -> None:
        """Pre-compute everything that depends on the frame resolution."""
        aspect_ratio = width / height
        deviation = (
            abs(aspect_ratio - CALIBRATION_ASPECT_RATIO) / CALIBRATION_ASPECT_RATIO
        )
        if deviation > ASPECT_RATIO_TOLERANCE:
            logger.warning(
                "Frame size %dx%d (aspect %.3f) is not 16:9; lens correction "
                "is calibrated for 16:9 and may be inaccurate.",
                width,
                height,
                aspect_ratio,
            )
        self.frame_width = width
        self.frame_height = height
        self._build_for_frame_size(width, height)

    @abstractmethod
    def _build_for_frame_size(self, width: int, height: int) -> None:
        """Build the resolution-dependent matrices and maps."""

    @abstractmethod
    def correct_frame(self, frame: np.ndarray) -> np.ndarray:
        """Return the lens-corrected version of a raw frame."""

    @abstractmethod
    def raw_points_to_corrected(self, points: np.ndarray) -> np.ndarray:
        """Map N x 2 pixel points from the raw image to the corrected image."""

    @abstractmethod
    def corrected_points_to_raw(self, points: np.ndarray) -> np.ndarray:
        """Map N x 2 pixel points from the corrected image to the raw image."""

    @abstractmethod
    def describe(self) -> str:
        """Short human-readable description for logs."""

    def corrected_box_to_raw(
        self, box: tuple[float, float, float, float]
    ) -> tuple[float, float, float, float]:
        """Convert an (x1, y1, x2, y2) box from the corrected to the raw image."""
        return self._convert_box(self.corrected_points_to_raw, box)

    def raw_box_to_corrected(
        self, box: tuple[float, float, float, float]
    ) -> tuple[float, float, float, float]:
        """Convert an (x1, y1, x2, y2) box from the raw to the corrected image."""
        return self._convert_box(self.raw_points_to_corrected, box)

    @staticmethod
    def _convert_box(
        convert_points, box: tuple[float, float, float, float]
    ) -> tuple[float, float, float, float]:
        """Convert a box by mapping its centre and the four edge midpoints."""
        x_min, y_min, x_max, y_max = box
        center_x = (x_min + x_max) / 2
        center_y = (y_min + y_max) / 2
        sample_points = np.array(
            [
                [center_x, center_y],
                [x_min, center_y],
                [x_max, center_y],
                [center_x, y_min],
                [center_x, y_max],
            ],
            dtype=np.float64,
        )
        center, left, right, top, bottom = convert_points(sample_points)
        width = abs(right[0] - left[0])
        height = abs(bottom[1] - top[1])
        return (
            float(center[0] - width / 2),
            float(center[1] - height / 2),
            float(center[0] + width / 2),
            float(center[1] + height / 2),
        )


class _DistortionLensCorrection(LensCorrection):
    """Shared logic of the lens models that have a distortion-coefficient array."""

    def __init__(
        self, coefficients: list[float], zoom: float, expected_coefficient_count: int
    ) -> None:
        super().__init__()
        if len(coefficients) != expected_coefficient_count:
            raise ValueError(
                f"{type(self).__name__} needs {expected_coefficient_count} coefficients, got {len(coefficients)}"
            )
        self.coefficients = [float(value) for value in coefficients]
        self.zoom = float(zoom)
        self.camera_matrix: np.ndarray | None = None
        self.corrected_camera_matrix: np.ndarray | None = None
        self._map_x: np.ndarray | None = None
        self._map_y: np.ndarray | None = None

    def _build_for_frame_size(self, width: int, height: int) -> None:
        # Focal length = width / 2 and the principal point at the image centre
        # is the convention the calibration was made with.
        self.camera_matrix = np.array(
            [[width / 2, 0, width / 2], [0, width / 2, height / 2], [0, 0, 1]],
            dtype=np.float64,
        )
        # The corrected image uses the same matrix with the focal length scaled
        # by the zoom, which crops away the black borders.
        self.corrected_camera_matrix = self.camera_matrix.copy()
        self.corrected_camera_matrix[0, 0] *= self.zoom
        self.corrected_camera_matrix[1, 1] *= self.zoom

        # float32 matrices and coefficients reproduce the previous
        # Defisheyer maps bit for bit.
        self._map_x, self._map_y = self._build_remap_tables(
            self.camera_matrix.astype(np.float32),
            self.corrected_camera_matrix.astype(np.float32),
            np.array(self.coefficients, dtype=np.float32),
            (width, height),
        )

    @abstractmethod
    def _build_remap_tables(
        self,
        camera_matrix: np.ndarray,
        corrected_camera_matrix: np.ndarray,
        coefficients: np.ndarray,
        frame_size: tuple[int, int],
    ) -> tuple[np.ndarray, np.ndarray]:
        """Return the two cv2.remap tables for this lens model."""

    def correct_frame(self, frame: np.ndarray) -> np.ndarray:
        if self._map_x is None or self._map_y is None:
            raise ValueError("Call prepare_for_frame_size(width, height) first.")
        return cv2.remap(
            frame,
            self._map_x,
            self._map_y,
            interpolation=cv2.INTER_LINEAR,
            borderMode=cv2.BORDER_CONSTANT,
        )

    def _require_prepared(self) -> None:
        if self.camera_matrix is None:
            raise ValueError("Call prepare_for_frame_size(width, height) first.")

    def _normalize_corrected_points(self, points: np.ndarray) -> np.ndarray:
        """Turn corrected-image pixels into normalised camera coordinates."""
        principal_point = self.corrected_camera_matrix[:2, 2]
        focal_lengths = np.array(
            [self.corrected_camera_matrix[0, 0], self.corrected_camera_matrix[1, 1]]
        )
        return (points - principal_point) / focal_lengths


class FisheyeLensCorrection(_DistortionLensCorrection):
    """OpenCV fisheye model with coefficients [k1, k2, k3, k4]."""

    def __init__(self, coefficients: list[float], zoom: float) -> None:
        super().__init__(coefficients, zoom, expected_coefficient_count=4)

    def _build_remap_tables(
        self, camera_matrix, corrected_camera_matrix, coefficients, frame_size
    ):
        return cv2.fisheye.initUndistortRectifyMap(
            camera_matrix,
            coefficients,
            np.eye(3),
            corrected_camera_matrix,
            frame_size,
            cv2.CV_16SC2,
        )

    def raw_points_to_corrected(self, points: np.ndarray) -> np.ndarray:
        """Map N x 2 raw pixel points to the corrected image."""
        self._require_prepared()
        raw_points = np.asarray(points, dtype=np.float64).reshape(-1, 2)
        corrected_points = self._undistort_points(raw_points)

        not_invertible = self._is_failed_inversion(corrected_points)
        if not_invertible.any():
            corrected_points[not_invertible] = (
                self._undistort_points_clamped_to_valid_range(
                    raw_points[not_invertible]
                )
            )
        return corrected_points

    def _undistort_points(self, raw_points: np.ndarray) -> np.ndarray:
        """Invert the fisheye model; OpenCV marks points it cannot invert with -1e6."""
        # The default of 10 iterations stops too early for points near the
        # edge of the valid range, so a larger iteration budget is given.
        corrected_points = cv2.fisheye.undistortPoints(
            raw_points.reshape(-1, 1, 2),
            self.camera_matrix,
            np.array(self.coefficients, dtype=np.float64),
            P=self.corrected_camera_matrix,
            criteria=UNDISTORT_POINTS_CRITERIA,
        )
        return corrected_points.reshape(-1, 2)

    @staticmethod
    def _is_failed_inversion(corrected_points: np.ndarray) -> np.ndarray:
        """True for rows that OpenCV could not invert (sentinel or non-finite values)."""
        return ~np.isfinite(corrected_points).all(axis=1) | (
            np.abs(corrected_points) >= FAILED_INVERSION_LIMIT
        ).any(axis=1)

    def _undistort_points_clamped_to_valid_range(
        self, raw_points: np.ndarray
    ) -> np.ndarray:
        """Invert points outside the valid range at the outermost invertible distance."""
        center = self.camera_matrix[:2, 2]
        offsets = raw_points - center
        invertible_scale = np.zeros(
            len(raw_points)
        )  # the centre can always be inverted
        failing_scale = np.ones(len(raw_points))
        for _ in range(CLAMP_BISECTION_STEPS):
            middle_scale = (invertible_scale + failing_scale) / 2
            candidates = self._undistort_points(
                center + offsets * middle_scale[:, None]
            )
            can_invert = ~self._is_failed_inversion(candidates)
            invertible_scale = np.where(can_invert, middle_scale, invertible_scale)
            failing_scale = np.where(can_invert, failing_scale, middle_scale)
        return self._undistort_points(center + offsets * invertible_scale[:, None])

    def corrected_points_to_raw(self, points: np.ndarray) -> np.ndarray:
        self._require_prepared()
        corrected_points = np.asarray(points, dtype=np.float64).reshape(-1, 2)
        normalized_points = self._normalize_corrected_points(corrected_points).reshape(
            -1, 1, 2
        )
        raw_points = cv2.fisheye.distortPoints(
            normalized_points,
            self.camera_matrix,
            np.array(self.coefficients, dtype=np.float64),
        )
        return raw_points.reshape(-1, 2)

    def describe(self) -> str:
        return f"FISHEYE coefficients={self.coefficients} zoom={self.zoom}"


class RadialLensCorrection(_DistortionLensCorrection):
    """OpenCV standard model with coefficients [k1, k2, p1, p2, k3]."""

    def __init__(self, coefficients: list[float], zoom: float) -> None:
        super().__init__(coefficients, zoom, expected_coefficient_count=5)

    def _build_remap_tables(
        self, camera_matrix, corrected_camera_matrix, coefficients, frame_size
    ):
        return cv2.initUndistortRectifyMap(
            camera_matrix,
            coefficients,
            np.eye(3),
            corrected_camera_matrix,
            frame_size,
            cv2.CV_16SC2,
        )

    def raw_points_to_corrected(self, points: np.ndarray) -> np.ndarray:
        self._require_prepared()
        raw_points = np.asarray(points, dtype=np.float64).reshape(-1, 1, 2)
        corrected_points = cv2.undistortPointsIter(
            raw_points,
            self.camera_matrix,
            np.array(self.coefficients, dtype=np.float64),
            None,
            self.corrected_camera_matrix,
            UNDISTORT_POINTS_CRITERIA,
        )
        return corrected_points.reshape(-1, 2)

    def corrected_points_to_raw(self, points: np.ndarray) -> np.ndarray:
        self._require_prepared()
        corrected_points = np.asarray(points, dtype=np.float64).reshape(-1, 2)
        normalized_points = self._normalize_corrected_points(corrected_points)
        # projectPoints applies the distortion to 3D points, so lift the
        # normalised coordinates onto the z = 1 plane; no rotation or shift.
        points_on_unit_plane = np.hstack(
            [normalized_points, np.ones((len(normalized_points), 1))]
        )
        raw_points, _ = cv2.projectPoints(
            points_on_unit_plane,
            np.zeros(3),
            np.zeros(3),
            self.camera_matrix,
            np.array(self.coefficients, dtype=np.float64),
        )
        return raw_points.reshape(-1, 2)

    def describe(self) -> str:
        return f"RADIAL coefficients={self.coefficients} zoom={self.zoom}"


class NoLensCorrection(LensCorrection):
    """Identity correction for cameras without lens distortion."""

    def _build_for_frame_size(self, width: int, height: int) -> None:
        # Nothing depends on the resolution.
        pass

    def correct_frame(self, frame: np.ndarray) -> np.ndarray:
        return frame

    def raw_points_to_corrected(self, points: np.ndarray) -> np.ndarray:
        return np.asarray(points, dtype=np.float64).reshape(-1, 2)

    def corrected_points_to_raw(self, points: np.ndarray) -> np.ndarray:
        return np.asarray(points, dtype=np.float64).reshape(-1, 2)

    def describe(self) -> str:
        return "NONE"
