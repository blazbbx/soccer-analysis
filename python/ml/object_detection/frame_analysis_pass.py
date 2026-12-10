import logging
import math
import time
from pathlib import Path

import numpy as np
import supervision as sv
from config import config
from object_detection.ball.ball_merge import ball_merge_distance, merge_ball_detections
from object_detection.detectors import PlayerDetections
from object_detection.frame_reader import FrameReader
from object_detection.match_settings import MatchSettings
from object_detection.model_registry import ModelRegistry
from object_detection.motion.background_model import RollingBackgroundModel
from object_detection.motion.motion_blob_finder import MotionBlobFinder
from object_detection.observation_store import FrameObservation, ObservationStore
from object_detection.players.player_boxes import PlayerBoxes
from object_detection.players.player_tracker import PlayerTracker
from object_detection.team_classifier import TeamClassifier

logger = logging.getLogger(__name__)


class FrameAnalysisPass:
    """Pass 1: tracks the players and stores what pass 2 needs."""

    _LOG_EVERY = 250

    def __init__(
        self, settings: MatchSettings, registry: ModelRegistry, store: ObservationStore
    ) -> None:
        self._settings = settings
        self._player_detector = registry.player_detector_for(settings.venue)
        self._ball_detector = registry.ball_detector()
        self._store = store
        self._team_classifier = TeamClassifier(
            settings.home_color, settings.away_color, settings.referee_color
        )

    def run(self, video_path: Path) -> tuple[sv.VideoInfo, PlayerBoxes]:
        reader = FrameReader(video_path, self._settings.lens_correction)
        info = reader.video_info
        if not (math.isfinite(info.fps) and info.fps > 0):
            msg = f"Video {video_path.name} has no valid frame rate: {info.fps!r}"
            raise ValueError(msg)
        logger.info(
            f"Pass 1: {info.width}x{info.height} @ {info.fps:.2f} fps, "
            f"about {info.total_frames} frames, "
            f"lens {self._settings.lens_correction.describe()}"
        )

        # Everything that depends on the video.
        self._blob_finder = MotionBlobFinder(info.width)
        self._merge_distance = ball_merge_distance(info.width)
        self._tracker = PlayerTracker(
            info.fps, np.array(self._settings.corners, dtype=np.float32)
        )
        self._background = RollingBackgroundModel(info.fps)

        # Warm up the background with the first few seconds.
        t0 = time.perf_counter()
        warmup_frames = 0
        for frame_index, frame in reader.first_frames(
            self._background.window_in_frames
        ):
            self._background.add(frame_index, frame)
            warmup_frames += 1
        logger.info(
            f"Pass 1: background warmed up with {warmup_frames} frames "
            f"in {time.perf_counter() - t0:.1f}s"
        )

        t0 = time.perf_counter()

        # A frame is analyzed after the next one is decoded
        previous_frame = current_frame = None
        current_index = -1
        for frame_index, frame in reader.all_frames():
            if frame_index >= warmup_frames:
                self._background.add(frame_index, frame)
            if current_frame is not None:
                before = frame if previous_frame is None else previous_frame
                self._analyze(current_index, current_frame, before, frame)
                self._log_progress(current_index, info.total_frames, t0)
            previous_frame, current_index, current_frame = (
                current_frame,
                frame_index,
                frame,
            )
        if current_frame is not None:
            before = current_frame if previous_frame is None else previous_frame
            self._analyze(current_index, current_frame, before, before)

        elapsed = time.perf_counter() - t0
        n = self._store.frame_count
        if n == 0:
            msg = f"No frame of video {video_path.name} could be decoded"
            raise RuntimeError(msg)
        logger.info(
            f"Pass 1 finished: {n} frames in {elapsed:.1f}s ({n / elapsed:.2f} fps)"
        )
        players = self._tracker.finish()
        logger.info(f"Player tracks: {players.track_count()}")
        video_info = sv.VideoInfo(
            width=info.width, height=info.height, fps=info.fps, total_frames=n
        )
        return video_info, players

    def _analyze(
        self,
        frame_index: int,
        frame: np.ndarray,
        previous_frame: np.ndarray,
        next_frame: np.ndarray,
    ) -> None:
        players = self._player_detector.detect(frame)
        self._track_players(frame_index, frame, players)
        balls = self._ball_detector.detect(frame)
        confident = players.boxes[players.confidences >= config.PLAYER_CONFIDENCE]
        background = self._background.background(frame_index)
        blobs = self._blob_finder.find(
            frame, previous_frame, next_frame, background, confident
        )
        blobs = merge_ball_detections(blobs, balls, self._merge_distance)
        self._store.append(FrameObservation(frame_index, confident, balls, blobs))

    def _track_players(
        self, frame_index: int, frame: np.ndarray, players: PlayerDetections
    ) -> None:
        teams = self._team_classifier.classify(frame, players.boxes)
        for i, is_referee in enumerate(players.is_referee):
            if is_referee:
                teams[i] = "referee"
        self._tracker.update(frame_index, players.boxes, players.confidences, teams)

    def _log_progress(self, frame_index: int, total: int | None, t0: float) -> None:
        n = frame_index + 1
        if n % self._LOG_EVERY != 0:
            return
        fps = n / (time.perf_counter() - t0)
        pct = n / total * 100.0 if total else 0.0
        logger.info(f"Pass 1: frame {n}/{total or '?'} ({pct:.1f}%), {fps:.2f} fps")
