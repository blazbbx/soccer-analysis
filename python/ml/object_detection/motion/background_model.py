from collections import deque

import numpy as np

WINDOW_SECONDS = 6.0
SAMPLES = 31


class RollingBackgroundModel:
    """The empty scene of a fixed camera, as median of frames over a window."""

    # Median in bands of rows
    _BAND_ROWS = 128

    def __init__(self, fps: float):
        self.window_in_frames = round(WINDOW_SECONDS * fps)
        self._sample_every = max(1, round(self.window_in_frames / SAMPLES))
        self._refresh_every = max(1, round(self.window_in_frames / 2))
        self._samples: deque[np.ndarray] = deque(maxlen=SAMPLES)
        self._background: np.ndarray | None = None

    def add(self, frame_index: int, frame: np.ndarray) -> None:
        if frame_index % self._sample_every == 0:
            self._samples.append(frame.copy())

    def background(self, frame_index: int) -> np.ndarray:
        if self._background is None or frame_index % self._refresh_every == 0:
            self._background = self._median_of_samples()
        return self._background

    def _median_of_samples(self) -> np.ndarray:
        h = self._samples[0].shape[0]
        out = np.empty(self._samples[0].shape, dtype=np.uint8)
        for y1 in range(0, h, self._BAND_ROWS):
            y2 = min(h, y1 + self._BAND_ROWS)
            band = np.stack([s[y1:y2] for s in self._samples])
            out[y1:y2] = np.median(band, axis=0).astype(np.uint8)
        return out
