import logging
import tempfile
from pathlib import Path

import numpy as np
import supervision as sv
from config import config
from object_detection.ball.ball_candidate_scorer import BallCandidateScorer
from object_detection.ball.ball_path_points import BallPathPoint, path_points
from object_detection.ball.ball_path_viterbi import BallPathViterbi
from object_detection.ball.scored_ball_candidates import build_ball_candidates
from object_detection.event_detector import detect_events
from object_detection.frame_analysis_pass import FrameAnalysisPass
from object_detection.match_settings import MatchSettings
from object_detection.minimap_calculator import MinimapCalculator
from object_detection.model_registry import ModelRegistry
from object_detection.observation_store import ObservationStore
from object_detection.tracking_output_writer import TrackingOutputWriter

logger = logging.getLogger(__name__)


class VideoFrameProcessor:
    """Pass 1 tracks the players and stores what it saw; pass 2 finds the ball path."""

    def __init__(self, settings: MatchSettings, registry: ModelRegistry) -> None:
        self.settings = settings
        self.registry = registry
        self.minimap = MinimapCalculator(
            source_corners=np.array(settings.corners), pitch=settings.pitch
        )

    def process(self, local_video_path: str) -> dict:
        video_path = Path(local_video_path)
        # 1-3 KB per frame, few hundred MB for a full match.
        with tempfile.TemporaryDirectory(
            prefix=f"observations_{self.settings.match_id}_"
        ) as tmp:
            store = ObservationStore(Path(tmp))
            info, players = FrameAnalysisPass(self.settings, self.registry, store).run(
                video_path
            )
            ball_path = self._ball_path(store, info)

        events = detect_events(
            ball_path, info.fps, self.settings.pitch, self._goal_lines()
        )
        logger.info(f"Events: {events}")
        return TrackingOutputWriter(self.minimap, info).write(
            players, ball_path, events
        )

    def _goal_lines(self) -> list[tuple[tuple[float, float], tuple[float, float]]]:
        lines = []
        for left, right in self.settings.goal_posts:
            (lx, ly), (rx, ry) = self.minimap.pixels_to_meters(np.array([left, right]))
            lines.append(((float(lx), float(ly)), (float(rx), float(ry))))
        return lines

    def _ball_path(
        self, store: ObservationStore, info: sv.VideoInfo
    ) -> list[BallPathPoint]:
        scorer = BallCandidateScorer(
            self.registry.ball_fallback_weights_for(self.settings.venue), self.minimap
        )
        scorer.fit(store)
        candidates = build_ball_candidates(store, scorer, self.minimap, info.width)
        logger.info(
            f"Ball candidates: {sum(len(c) for c in candidates.values())} "
            f"in {store.frame_count} frames"
        )

        nodes = BallPathViterbi(self.minimap, info.fps).solve(
            candidates, store.frame_count
        )
        path = path_points(nodes, info.fps, config.BALL_GAP_FILL_MAX_SECONDS)
        logger.info(f"Ball path: {len(nodes)} points found, {len(path)} written")
        return path
