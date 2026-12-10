from collections.abc import Iterator
from dataclasses import astuple, dataclass, fields
from pathlib import Path

import numpy as np
from object_detection.detectors import BallDetection
from object_detection.motion.motion_blob_finder import MotionBlob


@dataclass(frozen=True)
class FrameObservation:
    """What pass 1 saw in one frame and pass 2 needs."""

    frame_index: int
    player_boxes: np.ndarray  # N rows, 4 cols: x1, y1, x2, y2
    ball_detections: list[BallDetection]
    motion_blobs: list[MotionBlob]


class ObservationStore:
    """All frame observations, on disk as one compressed '.npz' per chunk."""

    FRAMES_PER_CHUNK = 500
    _BLOB_FIELDS = tuple(f.name for f in fields(MotionBlob))

    def __init__(self, folder: Path):
        self._folder = folder
        self._filling: list[FrameObservation] = []
        self._full_chunks = 0

    @property
    def frame_count(self) -> int:
        return self._full_chunks * self.FRAMES_PER_CHUNK + len(self._filling)

    def append(self, observation: FrameObservation) -> None:
        self._filling.append(observation)
        if len(self._filling) == self.FRAMES_PER_CHUNK:
            self._write_chunk(self._full_chunks, self._filling)
            self._full_chunks += 1
            self._filling = []

    def frames(self) -> Iterator[FrameObservation]:
        for n in range(self._full_chunks):
            yield from self._read_chunk(n)
        yield from self._filling

    def _chunk_path(self, n: int) -> Path:
        return self._folder / f"observations_{n:06d}.npz"

    def _write_chunk(self, n: int, observations: list[FrameObservation]) -> None:
        balls = [b for obs in observations for b in obs.ball_detections]
        blobs = [m for obs in observations for m in obs.motion_blobs]
        np.savez_compressed(
            self._chunk_path(n),
            frame_indices=np.array([obs.frame_index for obs in observations]),
            player_counts=np.array([len(obs.player_boxes) for obs in observations]),
            player_boxes=np.concatenate([obs.player_boxes for obs in observations]),
            ball_counts=np.array([len(obs.ball_detections) for obs in observations]),
            ball_boxes=np.array([b.box for b in balls], dtype=np.float32).reshape(
                -1, 4
            ),
            ball_confidences=np.array([b.confidence for b in balls], dtype=np.float32),
            blob_counts=np.array([len(obs.motion_blobs) for obs in observations]),
            blob_values=np.array([astuple(m) for m in blobs], dtype=np.float32).reshape(
                -1, len(self._BLOB_FIELDS)
            ),
        )

    def _read_chunk(self, n: int) -> list[FrameObservation]:
        with np.load(self._chunk_path(n)) as a:
            frame_indices = a["frame_indices"]
            player_ends = np.cumsum(a["player_counts"])
            ball_ends = np.cumsum(a["ball_counts"])
            blob_ends = np.cumsum(a["blob_counts"])
            player_boxes = a["player_boxes"]
            ball_boxes = a["ball_boxes"]
            ball_confidences = a["ball_confidences"]
            blob_values = a["blob_values"]

        out: list[FrameObservation] = []
        p0 = b0 = m0 = 0
        for i, frame_index in enumerate(frame_indices):
            p1, b1, m1 = player_ends[i], ball_ends[i], blob_ends[i]
            out.append(
                FrameObservation(
                    frame_index=int(frame_index),
                    player_boxes=player_boxes[p0:p1],
                    ball_detections=[
                        BallDetection(
                            box=ball_boxes[r], confidence=float(ball_confidences[r])
                        )
                        for r in range(b0, b1)
                    ],
                    motion_blobs=[
                        self._blob_from_row(blob_values[r]) for r in range(m0, m1)
                    ],
                )
            )
            p0, b0, m0 = p1, b1, m1
        return out

    def _blob_from_row(self, row: np.ndarray) -> MotionBlob:
        values = dict(zip(self._BLOB_FIELDS, (float(v) for v in row), strict=True))
        values["area"] = int(values["area"])
        return MotionBlob(**values)
