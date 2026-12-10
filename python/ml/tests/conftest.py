import numpy as np
import pytest

from object_detection.match_settings import PitchDimensions
from object_detection.minimap_calculator import MinimapCalculator
from tests.factories import CORNERS


@pytest.fixture
def pitch() -> MinimapCalculator:
    return MinimapCalculator(
        np.array(CORNERS, dtype=np.float32), PitchDimensions(100, 50, 3)
    )


@pytest.fixture
def polygon() -> np.ndarray:
    return np.array(CORNERS, dtype=np.float32).reshape(-1, 1, 2)
