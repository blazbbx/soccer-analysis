import math
from dataclasses import dataclass

import numpy as np
from config import config
from object_detection.ball.scored_ball_candidates import ScoredBallCandidate
from object_detection.minimap_calculator import MinimapCalculator


@dataclass(slots=True)
class BallPathNode:
    frame_index: int
    x: float  # corrected frame pixels
    y: float
    tx: float  # pitch meters
    ty: float
    linked: bool = False  # False where the path starts again without a physical link
    score: float = 0.0
    value: float = -math.inf
    previous: "BallPathNode | None" = None
    vx: float = 0.0  # m/s on the pitch
    vy: float = 0.0


def _logit(p: float) -> float:
    p = min(max(p, 0.0001), 1 - 0.0001)
    return math.log(p / (1 - p))


class BallPathViterbi:
    """Finds the best ball path through the video."""

    def __init__(self, minimap: MinimapCalculator, fps: float) -> None:
        self.minimap = minimap
        self.fps = fps
        self.max_skip = max(1, round(config.BALL_PATH_MAX_SKIP_SECONDS * fps))
        # Velocities between frames noisier as the fps grows.
        self.velocity_sigma = (
            config.BALL_PATH_VELOCITY_SIGMA_MPS
            * fps
            / config.BALL_VELOCITY_REFERENCE_FPS
        )

    def solve(
        self, candidates: dict[int, list[ScoredBallCandidate]], frame_count: int
    ) -> list[BallPathNode]:
        nodes_by_frame = self._nodes(candidates)
        best_end = None
        best_end_value = 0.0
        for frame in range(frame_count):
            for node in nodes_by_frame.get(frame, []):
                self._choose_previous(node, nodes_by_frame, best_end, best_end_value)
            for node in nodes_by_frame.get(frame, []):
                if node.value > best_end_value:
                    best_end = node
                    best_end_value = node.value

        path = []
        node = best_end
        while node is not None:
            path.append(node)
            node = node.previous
        path.reverse()
        return path

    def _nodes(
        self, candidates: dict[int, list[ScoredBallCandidate]]
    ) -> dict[int, list[BallPathNode]]:
        neutral = _logit(config.BALL_PATH_NEUTRAL_PROBABILITY)
        nodes_by_frame = {}
        for frame, in_frame in candidates.items():
            image_points = np.array([[c.x, c.y] for c in in_frame], dtype=np.float64)
            pitch_points = self.minimap.pixels_to_meters(image_points)
            nodes_by_frame[frame] = [
                BallPathNode(
                    frame,
                    float(c.x),
                    float(c.y),
                    float(pitch_points[i, 0]),
                    float(pitch_points[i, 1]),
                    score=_logit(c.probability) - neutral,
                )
                for i, c in enumerate(in_frame)
            ]
        return nodes_by_frame

    def _choose_previous(
        self,
        node: BallPathNode,
        nodes_by_frame: dict[int, list[BallPathNode]],
        best_end: BallPathNode | None,
        best_end_value: float,
    ) -> None:
        best_value = best_end_value - config.BALL_PATH_RESTART_COST
        node.previous = best_end
        node.linked = False
        node.vx = node.vy = 0.0

        for earlier in range(
            max(0, node.frame_index - self.max_skip), node.frame_index
        ):
            for previous in nodes_by_frame.get(earlier, []):
                seconds = (node.frame_index - earlier) / self.fps
                distance = math.hypot(node.tx - previous.tx, node.ty - previous.ty)
                if (
                    distance
                    > config.BALL_MAX_SPEED_MPS * seconds
                    + config.BALL_REACH_SLACK_METERS
                ):
                    continue
                vx = (node.tx - previous.tx) / seconds
                vy = (node.ty - previous.ty) / seconds
                cost = 0.0
                if previous.linked:
                    change = math.hypot(vx - previous.vx, vy - previous.vy)
                    cost = (change / self.velocity_sigma) ** 2 / 2
                if previous.value - cost > best_value:
                    best_value = previous.value - cost
                    node.previous = previous
                    node.linked = True
                    node.vx = vx
                    node.vy = vy

        node.value = best_value + node.score
