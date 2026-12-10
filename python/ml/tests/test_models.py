"""The real weights load and answer. Slow, so not part of the default run:
uv run pytest -m slow
"""

from pathlib import Path

import numpy as np
import pytest

from config import config
from object_detection.model_registry import ModelRegistry

WEIGHTS = [config.SOCCANA_MODEL_PATH, config.YOLO11M_MODEL_PATH, config.BALL_MODEL_PATH]

pytestmark = [
    pytest.mark.slow,
    pytest.mark.skipif(
        not all(Path(w).is_file() for w in WEIGHTS), reason="model weights not present"
    ),
]


@pytest.fixture(scope="module")
def registry() -> ModelRegistry:
    return ModelRegistry()


@pytest.mark.parametrize("venue", ["INDOOR", "OUTDOOR"])
def test_player_detector_finds_nobody_on_an_empty_frame(
    registry: ModelRegistry, venue: str
) -> None:
    found = registry.player_detector_for(venue).detect(
        np.zeros((720, 1280, 3), dtype=np.uint8)
    )
    assert found.boxes.shape == (0, 4)


def test_ball_detector_finds_no_ball_on_an_empty_frame(registry: ModelRegistry) -> None:
    assert (
        registry.ball_detector().detect(np.zeros((720, 1280, 3), dtype=np.uint8)) == []
    )


def test_outdoor_model_knows_referees(registry: ModelRegistry) -> None:
    assert registry.player_detector_for("OUTDOOR").detects_referees
