"""Run from python/ml/: uv run pytest tests/test_lens_correction.py."""

import numpy as np
import pytest
from soccer_shared.lens_correction import LensCorrection

WIDTH, HEIGHT = 1920, 1080
POINTS = np.array(
    [[960.0, 540.0], [300.0, 200.0], [1700.0, 900.0], [100.0, 1000.0], [1800.0, 150.0]],
)
FISHEYE = {"model": "FISHEYE", "coefficients": [0.12, -0.04, 0.08, -0.1], "zoom": 0.75}
RADIAL = {"model": "RADIAL", "coefficients": [-0.098, 0.0, 0.0, 0.0, 0.0], "zoom": 1.0}


def prepared(payload: dict) -> LensCorrection:
    lens = LensCorrection.from_message(payload)
    lens.prepare_for_frame_size(WIDTH, HEIGHT)
    return lens


@pytest.mark.parametrize("payload", [FISHEYE, RADIAL])
def test_raw_to_corrected_and_back(payload: dict) -> None:
    lens = prepared(payload)
    corrected = lens.raw_points_to_corrected(POINTS)
    np.testing.assert_allclose(
        lens.corrected_points_to_raw(corrected), POINTS, atol=0.5
    )


def test_no_correction_keeps_the_points() -> None:
    lens = prepared({"model": "NONE"})
    np.testing.assert_allclose(lens.raw_points_to_corrected(POINTS), POINTS)


def test_corrected_frame_has_the_size_of_the_raw_one() -> None:
    frame = np.zeros((HEIGHT, WIDTH, 3), dtype=np.uint8)
    assert prepared(FISHEYE).correct_frame(frame).shape == frame.shape


def test_unknown_model_is_rejected() -> None:
    with pytest.raises(ValueError, match="PANORAMIC"):
        LensCorrection.from_message({"model": "PANORAMIC"})
