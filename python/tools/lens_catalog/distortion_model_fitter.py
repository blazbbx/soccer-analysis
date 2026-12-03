"""Converts a lensfun distortion calibration into our OpenCV lens coefficients.

Production (`python/shared/soccer_shared/lens_correction.py`) corrects frames with OpenCV's
standard model (`RADIAL`, coefficients [k1, k2, p1, p2, k3]) or its fisheye
model (`FISHEYE`, coefficients [k1, k2, k3, k4]). Both use the camera matrix
fx = fy = width / 2, cx = width / 2, cy = height / 2, and an output camera matrix
whose focal length is scaled by `zoom`. This module fits those coefficients to
lensfun's own formulas; see `DistortionModelFitter` for the maths.
"""

import math
from abc import ABC, abstractmethod
from dataclasses import dataclass

import numpy as np
from scipy.optimize import least_squares

from lensfun_database import LensfunLens

# The fit is judged on a 1920-pixel-wide frame: our normalised coordinates are
# pixels divided by width / 2, so an error of e normalised units is e * 960 px.
REFERENCE_FRAME_WIDTH_PIXELS = 1920
MAXIMUM_FIT_ERROR_PIXELS = 1.5
SAMPLED_RADIUS_COUNT = 200

# Production maps raw points to the corrected image by inverting the model
# iteratively in OpenCV; a fit is only usable when that inversion lands within
# this distance of the true point everywhere in the frame.
MAXIMUM_INVERSION_ERROR_PIXELS = 0.1
INVERSION_CHECK_RADIUS_COUNT = 1000

# Half of the 36 x 24 mm full-frame diagonal: lensfun defines crop factors
# against it (NormalizedInMillimeters in libs/lensfun/modifier.cpp).
FULL_FRAME_HALF_DIAGONAL_MM = math.hypot(36.0, 24.0) / 2.0

# A rectilinear image stretches by tan(angle), which is unusable near 90 degrees.
# Fisheye lenses whose frame reaches further are fitted (and zoomed) only up to
# this incident angle.
MAXIMUM_INCIDENT_ANGLE_RADIANS = math.radians(80.0)

FISHEYE_FAMILY_LENS_TYPES = frozenset({"fisheye", "stereographic", "equisolid"})
RECTILINEAR_LENS_TYPES = frozenset({"rectilinear"})


class LensConversionError(Exception):
    """The lens cannot be expressed in our models at all (not a fit-quality issue).

    `reason` is a short stable key for statistics, `str(error)` the details.
    """

    def __init__(self, reason: str, detail: str) -> None:
        super().__init__(detail)
        self.reason = reason


@dataclass(frozen=True)
class FittedLens:
    """Coefficients in production's convention, ready for the catalog.

    `has_black_border` is True when even zoom 1 leaves black corners (pincushion
    lenses); zoom is never raised above 1.
    """

    model: str
    coefficients: list[float]
    zoom: float
    max_error_pixels: float
    has_black_border: bool = False


class LensfunRadialMapping:
    """lensfun's correction of one lens, expressed as functions of the incident angle.

    All radii are in our normalised raw-image units: pixel distance from the
    image centre divided by width / 2 (production's fx). The mapping follows
    lensfun 0.3's `lfModifier` (libs/lensfun/modifier.cpp, mod-coord.cpp):

    1. A ray at incident angle theta lands on lensfun's ideal (undistorted)
       image at radius rho_u = projection(theta, f), with
       rectilinear f tan(theta), fisheye (equidistant) f theta,
       stereographic 2 f tan(theta / 2), equisolid 2 f sin(theta / 2).
    2. The distortion maps it to the raw image (lensfun "Dist" callbacks; the
       undistorted radius goes in, the raw radius comes out):
       poly3  rho_d = rho_u (1 - k1 + k1 rho_u^2)
       poly5  rho_d = rho_u (1 + k1 rho_u^2 + k2 rho_u^4)
       ptlens rho_d = rho_u (a rho_u^3 + b rho_u^2 + c rho_u + 1 - a - b - c)
    3. lensfun radii are normalised so that 1 is half of the SHORTER side of the
       calibration frame (long side / short side = calibration aspect ratio A).
       We assume the video frame (aspect T, 16:9) is the largest T-shaped crop of
       the calibration frame — full width when A <= T, which is how cameras
       record 16:9 video from 4:3 / 3:2 sensors. Its half width is then
       min(A, T) lensfun units, so  rho = min(A, T) * u  for our radius u.
       (This is lensfun's `coordinate_correction` with the crop factor of that
       16:9 crop; the crop factor itself cancels for the distortion step.)
    4. The focal length f in lensfun units is
       f_mm / NormalizedInMillimeters, where
       NormalizedInMillimeters = 21.633 mm / sqrt(A^2 + 1) / crop_factor
       is half of the calibration sensor's short side in millimetres, and
       f_mm = real_focal / hugin_scale when a <real-focal-length> exists, else
       the nominal focal length (lfModifier::Initialize / GetRealFocalLength).
       hugin_scale = 1 - k1 (poly3), 1 - a - b - c (ptlens), 1 (poly5) is the
       distortion's slope at the centre.

    Our undistorted (pinhole) radius of the same ray is
    r_n = centre_scale * tan(theta) with centre_scale = hugin_scale * f / min(A, T),
    chosen so that raw radius ~ r_n near the centre, as production's fixed fx
    requires. For rectilinear lenses f cancels out of the raw radius -> r_n
    relation (r_n = hugin_scale * rho_u / min(A, T)); it only places the
    80-degree cap. For fisheye types it decides how strongly the projection is
    straightened.
    """

    def __init__(self, lens: LensfunLens, target_aspect_ratio: float) -> None:
        if lens.lens_type not in RECTILINEAR_LENS_TYPES | FISHEYE_FAMILY_LENS_TYPES:
            raise LensConversionError(
                f"unsupported projection {lens.lens_type}",
                f"lensfun projection '{lens.lens_type}' has no OpenCV equivalent",
            )
        self.lens_type = lens.lens_type
        self.distortion_model = lens.distortion.model
        self.parameters = lens.distortion.parameters
        self.target_aspect_ratio = target_aspect_ratio
        self.lensfun_units_per_our_unit = min(lens.aspect_ratio, target_aspect_ratio)

        self.hugin_scale = self._centre_slope_of_distortion()
        if self.hugin_scale <= 0:
            raise LensConversionError("invalid calibration", f"distortion slope at centre is {self.hugin_scale}")

        normalized_in_millimeters = FULL_FRAME_HALF_DIAGONAL_MM / math.sqrt(lens.aspect_ratio**2 + 1) / lens.crop_factor
        if lens.distortion.real_focal_length_mm is not None:
            focal_length_mm = lens.distortion.real_focal_length_mm / self.hugin_scale
        else:
            focal_length_mm = lens.distortion.focal_length_mm
        self.focal_length_in_lensfun_units = focal_length_mm / normalized_in_millimeters
        if self.focal_length_in_lensfun_units <= 0:
            raise LensConversionError("invalid calibration", "calibration without a focal length")

        self.centre_scale = self.hugin_scale * self.focal_length_in_lensfun_units / self.lensfun_units_per_our_unit

    @property
    def frame_corner_radius(self) -> float:
        """Raw radius of the 16:9 frame corner in our units (half width = 1)."""
        return math.hypot(1.0, 1.0 / self.target_aspect_ratio)

    def raw_radius_for_angle(self, angles: np.ndarray) -> np.ndarray:
        """Where lensfun says a ray at this incident angle lands in the raw frame."""
        undistorted_radius = self._ideal_projection(angles)
        return self._apply_distortion(undistorted_radius) / self.lensfun_units_per_our_unit

    def undistorted_radius_for_angle(self, angles: np.ndarray) -> np.ndarray:
        """Our pinhole radius r_n of a ray (what production's corrected image uses)."""
        return self.centre_scale * np.tan(angles)

    def largest_fittable_angle(self) -> float:
        """Incident angle of the frame corner, capped at 80 degrees.

        Raises `LensConversionError` when lensfun's curve folds back (stops
        increasing) before that, because such a curve cannot be inverted.
        """
        angles = np.linspace(0.0, MAXIMUM_INCIDENT_ANGLE_RADIANS, 4000)
        raw_radii = self.raw_radius_for_angle(angles)
        beyond_corner = np.nonzero(raw_radii >= self.frame_corner_radius)[0]
        last_index = beyond_corner[0] if len(beyond_corner) else len(angles) - 1
        if not np.all(np.diff(raw_radii[: last_index + 1]) > 0):
            raise LensConversionError("lensfun curve not monotonic", "lensfun's distortion folds back inside the frame")
        if len(beyond_corner) == 0:
            return MAXIMUM_INCIDENT_ANGLE_RADIANS
        return float(self.angles_for_raw_radii(np.array([self.frame_corner_radius]), angles[last_index])[0])

    def angles_for_raw_radii(self, raw_radii: np.ndarray, largest_angle: float) -> np.ndarray:
        """Invert `raw_radius_for_angle` by bisection (it is increasing below `largest_angle`)."""
        lower = np.zeros_like(raw_radii)
        upper = np.full_like(raw_radii, largest_angle)
        for _ in range(60):
            middle = (lower + upper) / 2
            too_far = self.raw_radius_for_angle(middle) > raw_radii
            upper = np.where(too_far, middle, upper)
            lower = np.where(too_far, lower, middle)
        return (lower + upper) / 2

    def _ideal_projection(self, angles: np.ndarray) -> np.ndarray:
        """lensfun's undistorted radius rho_u of a ray (geometry callbacks in mod-coord.cpp)."""
        focal = self.focal_length_in_lensfun_units
        if self.lens_type == "rectilinear":
            return focal * np.tan(angles)
        if self.lens_type == "fisheye":
            return focal * angles
        if self.lens_type == "stereographic":
            return 2 * focal * np.tan(angles / 2)
        return 2 * focal * np.sin(angles / 2)  # equisolid

    def _apply_distortion(self, undistorted_radius: np.ndarray) -> np.ndarray:
        r = undistorted_radius
        if self.distortion_model == "poly3":
            k1 = self.parameters["k1"]
            return r * (1 - k1 + k1 * r**2)
        if self.distortion_model == "poly5":
            k1, k2 = self.parameters["k1"], self.parameters["k2"]
            return r * (1 + k1 * r**2 + k2 * r**4)
        a, b, c = self.parameters["a"], self.parameters["b"], self.parameters["c"]
        return r * (a * r**3 + b * r**2 + c * r + 1 - a - b - c)

    def _centre_slope_of_distortion(self) -> float:
        if self.distortion_model == "poly3":
            return 1 - self.parameters["k1"]
        if self.distortion_model == "ptlens":
            return 1 - self.parameters["a"] - self.parameters["b"] - self.parameters["c"]
        return 1.0


class OpenCvLensModel(ABC):
    """One of production's two OpenCV models, as a radial function.

    Both models are radially symmetric around the principal point (production
    keeps p1 = p2 = 0), so a model is fully described by how it maps the
    undistorted pinhole radius r_n to the raw radius, both in units of fx.
    """

    name: str
    fitted_coefficient_count: int

    @abstractmethod
    def raw_radius(self, undistorted_radius: np.ndarray, coefficients: np.ndarray) -> np.ndarray:
        """Raw radius for the undistorted radius, exactly as OpenCV computes it."""

    @abstractmethod
    def catalog_coefficients(self, coefficients: np.ndarray) -> list[float]:
        """The coefficient array in the order production passes it to OpenCV."""

    @abstractmethod
    def undistorted_radius_like_opencv(self, raw_radii: np.ndarray, coefficients: np.ndarray) -> np.ndarray:
        """Invert `raw_radius` with the same iteration OpenCV runs in production.

        Production's `raw_points_to_corrected` relies on it; NaN marks radii
        where OpenCV gives up or returns a point on the wrong side.
        """


class OpenCvRadialModel(OpenCvLensModel):
    """cv2 standard model: r_d = r (1 + k1 r^2 + k2 r^4 + k3 r^6); tangential terms 0."""

    name = "RADIAL"
    fitted_coefficient_count = 3

    def raw_radius(self, undistorted_radius, coefficients):
        k1, k2, k3 = coefficients
        squared = undistorted_radius**2
        return undistorted_radius * (1 + k1 * squared + k2 * squared**2 + k3 * squared**3)

    def catalog_coefficients(self, coefficients):
        k1, k2, k3 = (float(value) for value in coefficients)
        return [k1, k2, 0.0, 0.0, k3]

    def undistorted_radius_like_opencv(self, raw_radii, coefficients):
        # cv2.undistortPointsIter (cvUndistortPointsInternal): fixed-point
        # iteration r = r_d / (1 + k1 r^2 + k2 r^4 + k3 r^6), at most 100 steps
        # with production's criteria; a negative factor aborts the point.
        k1, k2, k3 = coefficients
        radii = raw_radii.astype(np.float64).copy()
        failed = np.zeros(radii.shape, dtype=bool)
        for _ in range(100):
            squared = radii**2
            inverse_factor = 1.0 / (1 + k1 * squared + k2 * squared**2 + k3 * squared**3)
            failed |= inverse_factor < 0
            radii = np.where(failed, radii, raw_radii * inverse_factor)
        return np.where(failed, np.nan, radii)


class OpenCvFisheyeModel(OpenCvLensModel):
    """cv2.fisheye: theta = atan(r), r_d = theta (1 + k1 theta^2 + ... + k4 theta^8)."""

    name = "FISHEYE"
    fitted_coefficient_count = 4

    def raw_radius(self, undistorted_radius, coefficients):
        k1, k2, k3, k4 = coefficients
        theta = np.arctan(undistorted_radius)
        squared = theta**2
        return theta * (1 + k1 * squared + k2 * squared**2 + k3 * squared**3 + k4 * squared**4)

    def catalog_coefficients(self, coefficients):
        return [float(value) for value in coefficients]

    def undistorted_radius_like_opencv(self, raw_radii, coefficients):
        # cv2.fisheye.undistortPoints with its default criteria (production
        # passes none): Newton's method on theta starting at theta_d, at most
        # 10 steps, converged when a step is below 1e-8; a point whose theta
        # has not converged or flipped sign is returned as (-1e6, -1e6).
        k1, k2, k3, k4 = coefficients
        distorted_angles = np.minimum(raw_radii.astype(np.float64), math.pi / 2)
        angles = distorted_angles.copy()
        converged = distorted_angles <= 1e-8
        for _ in range(10):
            squared = angles**2
            value = angles * (1 + k1 * squared + k2 * squared**2 + k3 * squared**3 + k4 * squared**4)
            slope = 1 + 3 * k1 * squared + 5 * k2 * squared**2 + 7 * k3 * squared**3 + 9 * k4 * squared**4
            with np.errstate(divide="ignore", invalid="ignore"):
                step = (value - distorted_angles) / slope
            step = np.where(converged, 0.0, step)
            angles = angles - step
            converged |= np.abs(step) < 1e-8
        # tan() turns angles beyond 90 degrees into points on the wrong side.
        usable = converged & (angles >= 0) & (angles < math.pi / 2)
        return np.where(usable, np.tan(np.where(usable, angles, 0.0)), np.nan)


class BlackBorderFreeZoomFinder:
    """Finds the widest corrected view (smallest zoom <= 1) without black borders.

    A border point p of the corrected frame (in units of width / 2) comes from
    the raw point model(|p| / zoom) * p / |p|. The view is black-free when every
    border point lands inside the raw frame. For barrel distortion the edge
    midpoints, not the corners, hit the raw border first, so the whole border is
    checked. Points beyond the fitted range count as outside, because the
    coefficients are only valid inside it.
    """

    BORDER_SAMPLES_PER_EDGE = 200
    SMALLEST_ZOOM = 0.05

    def __init__(self, target_aspect_ratio: float) -> None:
        half_height = 1.0 / target_aspect_ratio
        self.half_height = half_height
        # One quadrant is enough: both models are radially symmetric.
        along_top = np.column_stack(
            [np.linspace(0.0, 1.0, self.BORDER_SAMPLES_PER_EDGE), np.full(self.BORDER_SAMPLES_PER_EDGE, half_height)]
        )
        along_right = np.column_stack(
            [np.ones(self.BORDER_SAMPLES_PER_EDGE), np.linspace(0.0, half_height, self.BORDER_SAMPLES_PER_EDGE)]
        )
        self.border_points = np.vstack([along_top, along_right])
        self.border_radii = np.hypot(self.border_points[:, 0], self.border_points[:, 1])

    def find(
        self, model: OpenCvLensModel, coefficients: np.ndarray, largest_valid_undistorted_radius: float
    ) -> tuple[float, bool]:
        """Return (zoom, has_black_border); zoom is rounded up to 4 decimals."""
        if not self._is_black_free(1.0, model, coefficients, largest_valid_undistorted_radius):
            return 1.0, True

        # Black-free at `upper`, not at `lower`; a smaller zoom shows more.
        lower, upper = self.SMALLEST_ZOOM, 1.0
        if self._is_black_free(lower, model, coefficients, largest_valid_undistorted_radius):
            upper = lower
        else:
            for _ in range(50):
                middle = (lower + upper) / 2
                if self._is_black_free(middle, model, coefficients, largest_valid_undistorted_radius):
                    upper = middle
                else:
                    lower = middle
        # Rounding up keeps the stored zoom on the black-free side.
        return min(1.0, math.ceil(upper * 10000) / 10000), False

    def _is_black_free(
        self,
        zoom: float,
        model: OpenCvLensModel,
        coefficients: np.ndarray,
        largest_valid_undistorted_radius: float,
    ) -> bool:
        undistorted_radii = self.border_radii / zoom
        if np.any(undistorted_radii > largest_valid_undistorted_radius * (1 + 1e-9)):
            return False
        scale = model.raw_radius(undistorted_radii, coefficients) / self.border_radii
        raw_points = self.border_points * scale[:, np.newaxis]
        tolerance = 1e-9
        return bool(
            np.all(raw_points[:, 0] <= 1.0 + tolerance) and np.all(raw_points[:, 1] <= self.half_height + tolerance)
        )


class DistortionModelFitter:
    """Fits production's FISHEYE / RADIAL coefficients to a lensfun calibration.

    For each lens:
    1. 200 raw radii are sampled evenly from the centre to the corner of a
       16:9 frame (or to 80 degrees off-axis for very wide fisheyes).
    2. Each raw radius is traced back through lensfun's formulas (see
       `LensfunRadialMapping` for the exact formula and normalisation) to the
       incident angle theta, and from there to our pinhole radius
       r_n = centre_scale * tan(theta).
    3. `scipy.optimize.least_squares` fits our model's r_n -> raw radius curve
       to those pairs: `FISHEYE` (k1..k4) for lensfun types fisheye,
       stereographic and equisolid, `RADIAL` (k1, k2, k3; p1 = p2 = 0) for
       rectilinear lenses. Other lensfun types raise `LensConversionError`.
    4. The worst residual, in pixels on a 1920-wide frame, is the fit error.
       Fallback for rectilinear lenses: when the RADIAL fit is off by more than
       1.5 px, the FISHEYE model is fitted to the same pairs and used if it
       stays within 1.5 px. OpenCV's radial model has only odd powers of r, so
       it cannot follow lensfun's ptlens curves (which also have r^2 and r^4
       terms) on strongly distorted wide lenses; the fisheye model's
       polynomial in atan(r) can. Both models produce a rectilinear image, so
       the result is the same correction. Only when both fits are above
       1.5 px is the lens rejected (`fit` returns None).
    5. A fit is accepted only if its curve keeps increasing over the fitted
       range and OpenCV's own iterative inversion (what production runs for
       raw -> corrected points) recovers every raw radius of the frame within
       0.1 px. The fisheye model's Newton iteration (10 steps by default)
       diverges for some large-coefficient fits; those are treated like a
       failed fit, so a rectilinear lens moves on to the fallback model.
    6. `zoom` is the widest view whose corrected frame has no black border
       (`BlackBorderFreeZoomFinder`), never above 1.
    """

    def __init__(self) -> None:
        self._radial_model = OpenCvRadialModel()
        self._fisheye_model = OpenCvFisheyeModel()

    def fit(self, lens: LensfunLens, target_aspect_ratio: float = 16 / 9) -> FittedLens | None:
        """Fit the lens, or return None when no model is within 1.5 px.

        Raises `LensConversionError` when the lens cannot be converted at all.
        """
        mapping = LensfunRadialMapping(lens, target_aspect_ratio)
        if lens.lens_type in FISHEYE_FAMILY_LENS_TYPES:
            candidate_models = [self._fisheye_model]
        else:
            # The fisheye model is the fallback for rectilinear lenses the
            # radial model cannot follow (see the class docstring).
            candidate_models = [self._radial_model, self._fisheye_model]

        largest_angle = mapping.largest_fittable_angle()
        largest_raw_radius = float(mapping.raw_radius_for_angle(np.array([largest_angle]))[0])
        raw_radii = np.linspace(0.0, largest_raw_radius, SAMPLED_RADIUS_COUNT + 1)[1:]
        angles = mapping.angles_for_raw_radii(raw_radii, largest_angle)
        undistorted_radii = mapping.undistorted_radius_for_angle(angles)

        largest_undistorted_radius = float(undistorted_radii[-1])
        check_raw_radii = np.linspace(0.0, largest_raw_radius, INVERSION_CHECK_RADIUS_COUNT)
        unusable_reason = None
        for model in candidate_models:
            coefficients, max_error_pixels = self._least_squares_fit(model, undistorted_radii, raw_radii)
            if max_error_pixels > MAXIMUM_FIT_ERROR_PIXELS:
                continue
            unusable_reason = self._unusable_reason(model, coefficients, largest_undistorted_radius, check_raw_radii)
            if unusable_reason is None:
                break
        else:
            if unusable_reason is not None:
                # A model was close enough but production could not use it.
                raise LensConversionError(unusable_reason, f"no usable model ({unusable_reason})")
            return None

        zoom, has_black_border = BlackBorderFreeZoomFinder(target_aspect_ratio).find(
            model, coefficients, largest_undistorted_radius
        )
        return FittedLens(
            model=model.name,
            coefficients=model.catalog_coefficients(coefficients),
            zoom=zoom,
            max_error_pixels=max_error_pixels,
            has_black_border=has_black_border,
        )

    @staticmethod
    def _least_squares_fit(
        model: OpenCvLensModel, undistorted_radii: np.ndarray, raw_radii: np.ndarray
    ) -> tuple[np.ndarray, float]:
        """Coefficients of `model` for the sampled pairs and their worst error in pixels."""
        pixels_per_unit = REFERENCE_FRAME_WIDTH_PIXELS / 2

        def residuals_in_pixels(coefficients: np.ndarray) -> np.ndarray:
            return (model.raw_radius(undistorted_radii, coefficients) - raw_radii) * pixels_per_unit

        solution = least_squares(residuals_in_pixels, np.zeros(model.fitted_coefficient_count))
        max_error_pixels = float(np.max(np.abs(residuals_in_pixels(solution.x))))
        return solution.x, max_error_pixels

    @staticmethod
    def _unusable_reason(
        model: OpenCvLensModel,
        coefficients: np.ndarray,
        largest_undistorted_radius: float,
        check_raw_radii: np.ndarray,
    ) -> str | None:
        """Why production could not use this fit, or None when it can."""
        undistorted_radii = np.linspace(0.0, largest_undistorted_radius, 2000)
        if not np.all(np.diff(model.raw_radius(undistorted_radii, coefficients)) > 0):
            # A curve that folds back has no unique inverse.
            return "fitted model not monotonic"

        recovered = model.undistorted_radius_like_opencv(check_raw_radii, coefficients)
        if np.any(np.isnan(recovered)):
            return "not invertible by OpenCV"
        reprojection_error_pixels = (
            np.abs(model.raw_radius(recovered, coefficients) - check_raw_radii) * REFERENCE_FRAME_WIDTH_PIXELS / 2
        )
        if np.max(reprojection_error_pixels) > MAXIMUM_INVERSION_ERROR_PIXELS:
            return "not invertible by OpenCV"
        return None
