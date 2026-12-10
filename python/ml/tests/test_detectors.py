"""The detector wrappers on a fake Ultralytics model, so no weights are loaded."""

from dataclasses import dataclass, field

import numpy as np
import pytest

from config import config
from object_detection.detectors import BallDetector, PlayerDetector

OUTDOOR_CLASSES = {0: "Ball", 1: "Player", 2: "Referee"}
COCO_CLASSES = {0: "person", 32: "sports ball"}


class Tensor:
    """What the wrappers use of a torch tensor."""

    def __init__(self, values: list) -> None:
        self._values = np.array(values, dtype=np.float32)

    def cpu(self) -> "Tensor":
        return self

    def numpy(self) -> np.ndarray:
        return self._values


@dataclass
class Boxes:
    xyxy: Tensor
    conf: Tensor
    cls: Tensor


@dataclass
class Result:
    boxes: Boxes


@dataclass
class FakeYolo:
    names: dict[int, str]
    detections: list[tuple[list[float], float, int]]  # box, confidence, class id
    calls: list[dict] = field(default_factory=list)

    def predict(self, frame: np.ndarray, **kwargs: object) -> list[Result]:
        self.calls.append(kwargs)
        boxes = [d[0] for d in self.detections] or np.zeros((0, 4))
        return [
            Result(
                Boxes(
                    xyxy=Tensor(boxes),
                    conf=Tensor([d[1] for d in self.detections]),
                    cls=Tensor([d[2] for d in self.detections]),
                )
            )
        ]


FRAME = np.zeros((720, 1280, 3), dtype=np.uint8)


def test_outdoor_model_keeps_players_and_flags_referees() -> None:
    model = FakeYolo(
        OUTDOOR_CLASSES,
        [([0, 0, 10, 10], 0.9, 1), ([20, 0, 30, 10], 0.8, 2), ([40, 0, 45, 5], 0.7, 0)],
    )
    detector = PlayerDetector(model, None, "Referee", "Player")

    found = detector.detect(FRAME)

    assert found.boxes.tolist() == [[0, 0, 10, 10], [20, 0, 30, 10]]
    assert found.is_referee.tolist() == [False, True]
    assert found.confidences.tolist() == pytest.approx([0.9, 0.8])


def test_coco_model_keeps_people_and_has_no_referees() -> None:
    model = FakeYolo(
        COCO_CLASSES, [([0, 0, 10, 10], 0.9, 0), ([40, 0, 45, 5], 0.7, 32)]
    )
    detector = PlayerDetector(model, 1280, None, "person")

    found = detector.detect(FRAME)

    assert len(found.boxes) == 1
    assert not found.is_referee.any()
    assert not detector.detects_referees


def test_no_detections_give_empty_arrays() -> None:
    detector = PlayerDetector(FakeYolo(COCO_CLASSES, []), 1280, None, "person")
    found = detector.detect(FRAME)
    assert found.boxes.shape == (0, 4)
    assert len(found.confidences) == len(found.is_referee) == 0


def test_player_detector_asks_for_weak_detections_at_its_input_size() -> None:
    model = FakeYolo(COCO_CLASSES, [])
    PlayerDetector(model, 1280, None, "person").detect(FRAME)
    assert model.calls[0]["imgsz"] == 1280
    assert model.calls[0]["conf"] == config.PLAYER_LOW_CONFIDENCE


def test_unknown_class_name_is_an_error() -> None:
    with pytest.raises(RuntimeError, match="Goalkeeper"):
        PlayerDetector(FakeYolo(COCO_CLASSES, []), None, "Goalkeeper", "person")


def test_ball_detections_are_sorted_best_first() -> None:
    model = FakeYolo({0: "ball"}, [([0, 0, 5, 5], 0.2, 0), ([9, 9, 14, 14], 0.8, 0)])
    found = BallDetector(model).detect(FRAME)
    assert [d.confidence for d in found] == pytest.approx([0.8, 0.2])


@pytest.mark.parametrize(
    ("width", "input_size"), [(1000, 1024), (1920, 1920), (3840, 2560)]
)
def test_ball_detector_runs_at_the_frame_width_up_to_a_limit(
    width: int, input_size: int
) -> None:
    model = FakeYolo({0: "ball"}, [])
    BallDetector(model).detect(np.zeros((10, width, 3), dtype=np.uint8))
    assert model.calls[0]["imgsz"] == input_size
