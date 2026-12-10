from dataclasses import dataclass
from itertools import pairwise

from object_detection.ball.ball_path_viterbi import BallPathNode


@dataclass(frozen=True)
class BallPathPoint:
    frame_index: int
    x: float  # corrected frame pixels
    y: float
    tx: float  # pitch meters
    ty: float
    filled: bool = False


def path_points(
    nodes: list[BallPathNode], fps: float, max_gap_seconds: float
) -> list[BallPathPoint]:
    """The output points of the ball path, with short gaps between linked points filled."""
    path = [BallPathPoint(n.frame_index, n.x, n.y, n.tx, n.ty) for n in nodes]
    max_gap = round(max_gap_seconds * fps)
    for a, b in pairwise(nodes):
        gap = b.frame_index - a.frame_index
        if not b.linked or gap <= 1 or gap > max_gap:
            continue
        for frame in range(a.frame_index + 1, b.frame_index):
            share = (frame - a.frame_index) / gap
            path.append(
                BallPathPoint(
                    frame,
                    a.x + share * (b.x - a.x),
                    a.y + share * (b.y - a.y),
                    a.tx + share * (b.tx - a.tx),
                    a.ty + share * (b.ty - a.ty),
                    filled=True,
                )
            )
    return sorted(path, key=lambda p: p.frame_index)
