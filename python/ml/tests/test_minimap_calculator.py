import numpy as np
import pytest

from object_detection.match_settings import PitchDimensions
from object_detection.minimap_calculator import MinimapCalculator


def test_image_points_map_to_meters(pitch: MinimapCalculator) -> None:
    points = np.array([[0, 0], [500, 250], [1000, 500]], dtype=np.float32)
    np.testing.assert_allclose(
        pitch.pixels_to_meters(points), [[0, 0], [50, 25], [100, 50]], atol=1e-3
    )


def test_points_off_the_pitch_are_recognized(pitch: MinimapCalculator) -> None:
    points = np.array([[500, 250], [-10, 250], [500, 600]], dtype=np.float64)
    assert pitch.is_on_pitch(points).tolist() == [True, False, False]


def test_scale_of_a_flat_view_is_the_same_everywhere(pitch: MinimapCalculator) -> None:
    scale = pitch.horizontal_pixels_per_meter_at(np.array([[100, 100], [900, 400]]))
    assert scale.tolist() == pytest.approx([10, 10], rel=1e-3)


def test_far_side_of_a_perspective_view_has_fewer_pixels_per_meter() -> None:
    # The far touchline is shorter in the image than the near one.
    corners = np.array(
        [[300, 100], [700, 100], [1000, 500], [0, 500]], dtype=np.float32
    )
    minimap = MinimapCalculator(corners, PitchDimensions(40, 20, 3))
    far, near = minimap.horizontal_pixels_per_meter_at(
        np.array([[500, 110], [500, 490]])
    )
    assert far < near


def test_no_points_give_no_scale(pitch: MinimapCalculator) -> None:
    assert len(pitch.horizontal_pixels_per_meter_at(np.zeros((0, 2)))) == 0
