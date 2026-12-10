from collections.abc import Iterator
from itertools import islice
from pathlib import Path

import cv2
import numpy as np
import supervision as sv
from soccer_shared.lens_correction import LensCorrection


class FrameReader:
    """Reads the lens-corrected frames of one video from the start."""

    def __init__(self, video_path: Path, lens_correction: LensCorrection):
        self._video_path = video_path
        self._lens = lens_correction
        self._video_info = sv.VideoInfo.from_video_path(str(self._video_path))
        lens_correction.prepare_for_frame_size(
            self._video_info.width, self._video_info.height
        )

    @property
    def video_info(self) -> sv.VideoInfo:
        return self._video_info

    def first_frames(self, count: int) -> Iterator[tuple[int, np.ndarray]]:
        return islice(self.all_frames(), count)

    def all_frames(self) -> Iterator[tuple[int, np.ndarray]]:
        cap = self._open_capture()
        try:
            frame_index = 0
            while True:
                ok, raw = cap.read()
                if not ok:
                    return
                yield frame_index, self._lens.correct_frame(raw)
                frame_index += 1
        finally:
            cap.release()

    def _open_capture(self) -> cv2.VideoCapture:
        cap = cv2.VideoCapture(str(self._video_path))
        if not cap.isOpened():
            msg = f"Could not open video {self._video_path}"
            raise RuntimeError(msg)
        return cap
