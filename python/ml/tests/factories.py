"""Shared test data that is not a fixture."""

import numpy as np

# 10 px per meter on a 100 x 50 m pitch.
CORNERS = [(0, 0), (1000, 0), (1000, 500), (0, 500)]


def player_box(x: float, y: float, h: float = 40.0) -> np.ndarray:
    """A person's box whose foot point is (x, y)."""
    return np.array([x - h / 4, y - h, x + h / 4, y], dtype=np.float64)
