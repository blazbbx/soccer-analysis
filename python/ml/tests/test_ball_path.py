from dataclasses import dataclass

from object_detection.ball.ball_path_viterbi import BallPathViterbi


@dataclass
class Candidate:
    x: float
    y: float
    probability: float


def Candidates(frame_count, by_frame):  # noqa: N802
    return by_frame, frame_count


def solve(pitch, candidates, fps=25.0):
    by_frame, frame_count = candidates
    return BallPathViterbi(pitch, fps).solve(by_frame, frame_count)


def rolling_ball(n, p=0.6, weak=()):
    by_frame = {}
    for i in range(n):
        by_frame[i] = [
            Candidate(100 + 4 * i, 250, 0.05 if i in weak else p),
            Candidate(900, 450, 0.12),
        ]
    return Candidates(n, by_frame)


def test_viterbi_follows_ball(pitch):
    nodes = solve(pitch, rolling_ball(30))
    assert len(nodes) == 30
    for node in nodes:
        assert abs(node.x - (100 + 4 * node.frame_index)) < 1
        assert abs(node.y - 250) < 1
    assert all(node.linked for node in nodes[1:])


def test_viterbi_jump_is_restart(pitch):
    by_frame = {i: [Candidate(100, 100, 0.8)] for i in range(10)}
    by_frame.update({i: [Candidate(900, 400, 0.8)] for i in range(10, 20)})
    nodes = solve(pitch, Candidates(20, by_frame))
    node_at_10 = next(n for n in nodes if n.frame_index == 10)
    assert not node_at_10.linked


def test_viterbi_skips_weak_frames(pitch):
    nodes = solve(pitch, rolling_ball(30, weak=(10, 11, 12)))
    frames = [n.frame_index for n in nodes]
    assert not {10, 11, 12} & set(frames)
    assert next(n for n in nodes if n.frame_index == 13).linked


def test_viterbi_empty(pitch):
    assert solve(pitch, Candidates(20, {})) == []


# ---------------------------------------------------------------- path points
import numpy as np  # noqa: E402

from object_detection.ball.ball_path_points import path_points  # noqa: E402
from object_detection.ball.ball_path_viterbi import BallPathNode  # noqa: E402


def node(pitch, frame, x, y, linked=True):
    tx, ty = pitch.pixels_to_meters(np.array([[x, y]], dtype=np.float64))[0]
    return BallPathNode(frame, float(x), float(y), float(tx), float(ty), linked)


def test_points_use_homography(pitch):
    nodes = [node(pitch, i, 100 + 3 * i, 200 + i, linked=i > 0) for i in range(20)]
    for point in path_points(nodes, 25.0, 0.5):
        tx, ty = pitch.pixels_to_meters(
            np.array([[point.x, point.y]], dtype=np.float64)
        )[0]
        assert abs(point.tx - tx) < 1e-6
        assert abs(point.ty - ty) < 1e-6


def test_gaps_filled_between_linked_points_only(pitch):
    nodes = [
        node(pitch, 0, 100, 100, linked=False),
        node(pitch, 5, 110, 100),
        node(pitch, 8, 400, 300, linked=False),
        node(pitch, 28, 420, 300),
    ]
    path = path_points(nodes, 25.0, 0.5)
    assert [p.frame_index for p in path] == [0, 1, 2, 3, 4, 5, 8, 28]
    assert [p.frame_index for p in path if p.filled] == [1, 2, 3, 4]
    middle = next(p for p in path if p.frame_index == 2)
    assert abs(middle.x - 104) < 1e-6


def test_path_points_empty():
    assert path_points([], 25.0, 0.5) == []


def jittery_ball(n, p):
    """Rolls 1 px per frame with +-0.5 px of vertical jitter."""
    return Candidates(
        n,
        {i: [Candidate(100 + i, 250 + (0.5 if i % 2 else -0.5), p)] for i in range(n)},
    )


def test_viterbi_keeps_jittery_ball_at_60fps(pitch):
    assert len(solve(pitch, jittery_ball(60, 0.2), fps=60.0)) == 60
