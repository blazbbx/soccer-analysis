import math
from dataclasses import dataclass

import numpy as np
from config import config
from ultralytics import YOLO


@dataclass(frozen=True)
class PlayerDetections:
    """People in one frame, as parallel arrays."""

    boxes: np.ndarray  # N rows, 4 cols: x1, y1, x2, y2
    confidences: np.ndarray
    is_referee: np.ndarray


@dataclass(frozen=True)
class BallDetection:
    box: np.ndarray  # x1, y1, x2, y2 in corrected frame pixels
    confidence: float


def _class_id(model: YOLO, class_name: str) -> int:
    """Converts YOLO class id into class name."""
    for i, name in model.names.items():
        if name == class_name:
            return i
    msg = f"Model has no class {class_name!r}; available classes: {model.names}"
    raise RuntimeError(msg)


class PlayerDetector:
    """Finds players, and referees if the model has that class."""

    def __init__(
        self,
        model: YOLO,
        input_size: int | None,  # None means the size is stored in the checkpoint.
        referee_class_name: str | None,
        player_class_name: str,
    ):
        self._model = model
        self._input_size = input_size
        self._player_id = _class_id(model, player_class_name)
        self._referee_id = (
            _class_id(model, referee_class_name) if referee_class_name else None
        )

    @property
    def detects_referees(self) -> bool:
        return self._referee_id is not None

    def detect(self, frame: np.ndarray) -> PlayerDetections:
        args: dict = {
            "conf": config.PLAYER_LOW_CONFIDENCE,
            "iou": config.NMS_IOU,
            "verbose": False,
        }
        if self._input_size:
            args["imgsz"] = self._input_size
        result = self._model.predict(frame, **args)[0]

        cls = result.boxes.cls.cpu().numpy().astype(int)
        is_referee = (
            cls == self._referee_id
            if self._referee_id is not None
            else np.zeros(len(cls), dtype=bool)
        )
        keep = (cls == self._player_id) | is_referee
        return PlayerDetections(
            boxes=result.boxes.xyxy.cpu().numpy()[keep],
            confidences=result.boxes.conf.cpu().numpy()[keep],
            is_referee=is_referee[keep],
        )


class BallDetector:
    """Finds ball candidates above a low confidence; later steps pick the ball."""

    _STRIDE = 32  # YOLO input size must be a multiple of this

    def __init__(self, model: YOLO):
        self._model = model

    def detect(self, frame: np.ndarray) -> list[BallDetection]:
        """Searches the whole frame at its own width, best first."""
        w = frame.shape[1]
        input_size = min(
            config.BALL_MAX_INPUT_SIZE, math.ceil(w / self._STRIDE) * self._STRIDE
        )
        result = self._model.predict(
            frame,
            conf=config.BALL_LOW_CONFIDENCE,
            iou=config.NMS_IOU,
            imgsz=input_size,
            verbose=False,
        )[0]
        boxes = result.boxes.xyxy.cpu().numpy()
        confs = result.boxes.conf.cpu().numpy()
        out = [
            BallDetection(box=box, confidence=float(conf))
            for box, conf in zip(boxes, confs, strict=True)
        ]
        return sorted(out, key=lambda d: d.confidence, reverse=True)
