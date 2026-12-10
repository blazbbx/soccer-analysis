"""Run from python/ml/: uv run pytest tests/test_event_detector.py."""

from object_detection.ball.ball_path_points import BallPathPoint
from object_detection.event_detector import detect_events
from object_detection.match_settings import PitchDimensions

FPS = 25.0
PITCH = PitchDimensions(
    length_in_meters=40.0, width_in_meters=20.0, goal_width_in_meters=3.0
)
NO_EVENTS = {"goal": [], "corner": [], "freekick": []}


def resting(
    first: int, seconds: float, tx: float, ty: float, fps: float = FPS
) -> list[BallPathPoint]:
    return [
        BallPathPoint(first + i, 0.0, 0.0, tx, ty) for i in range(round(seconds * fps))
    ]


def rolling(first: int, seconds: float) -> list[BallPathPoint]:
    return [
        BallPathPoint(first + i, 0.0, 0.0, 5.0 + 0.4 * i, 10.0)
        for i in range(round(seconds * FPS))
    ]


def into_goal(first: int, goal_x: float) -> list[BallPathPoint]:
    """The ball rolls into the goal at goal_x and is last seen on the goal line."""
    step = -0.2 if goal_x == 0 else 0.2
    return [
        BallPathPoint(first + i, 0.0, 0.0, goal_x - step * (24 - i), 10.0)
        for i in range(25)
    ]


def kickoff(first: int) -> list[BallPathPoint]:
    return resting(first, 3, 20.0, 10.0)


def test_rest_on_the_pitch_is_a_free_kick() -> None:
    path = rolling(0, 2) + resting(50, 3, 15.0, 8.0) + rolling(125, 1)
    assert detect_events(path, FPS, PITCH)["freekick"] == [50]


def test_short_rest_is_nothing() -> None:
    assert detect_events(resting(0, 1, 15.0, 8.0), FPS, PITCH) == NO_EVENTS


def test_rest_near_a_corner_is_a_corner() -> None:
    assert detect_events(resting(10, 3, 39.2, 19.5), FPS, PITCH)["corner"] == [10]


def test_rest_survives_short_detection_gaps() -> None:
    path = resting(0, 3, 15.0, 8.0)[::5]
    assert detect_events(path, FPS, PITCH)["freekick"] == [0]


def test_filled_points_are_ignored() -> None:
    path = [BallPathPoint(i, 0.0, 0.0, 15.0, 8.0, filled=True) for i in range(100)]
    assert detect_events(path, FPS, PITCH) == NO_EVENTS


def test_same_rule_at_a_higher_frame_rate() -> None:
    path = resting(0, 3, 15.0, 8.0, fps=50.0)
    assert detect_events(path, 50.0, PITCH)["freekick"] == [0]


def test_kickoff_is_not_a_free_kick() -> None:
    assert detect_events(kickoff(0), FPS, PITCH) == NO_EVENTS


def test_ball_lost_in_the_goal_then_kickoff_is_a_goal() -> None:
    path = into_goal(0, 0.0) + kickoff(25 * 30)
    assert detect_events(path, FPS, PITCH)["goal"] == [24]


def test_kickoff_without_the_ball_lost_in_a_goal_is_no_goal() -> None:
    path = rolling(0, 1) + kickoff(25 * 30)
    assert detect_events(path, FPS, PITCH)["goal"] == []


def test_kickoff_long_after_is_no_goal() -> None:
    path = into_goal(0, 0.0) + kickoff(25 * 300)
    assert detect_events(path, FPS, PITCH)["goal"] == []


def test_confirmed_goal_line_is_used() -> None:
    path = into_goal(0, 0.0) + kickoff(25 * 30)
    elsewhere = [((0.0, 0.5), (0.0, 3.5))]
    assert detect_events(path, FPS, PITCH, elsewhere)["goal"] == []


def test_side_without_a_confirmed_goal_uses_the_default_line() -> None:
    path = into_goal(0, 40.0) + kickoff(25 * 30)
    only_left = [((0.0, 8.5), (0.0, 11.5))]
    assert detect_events(path, FPS, PITCH, only_left)["goal"] == [24]


def test_moving_ball_is_nothing() -> None:
    assert detect_events(rolling(0, 5), FPS, PITCH) == NO_EVENTS


def test_two_rests_give_two_free_kicks() -> None:
    path = resting(0, 3, 10.0, 10.0) + rolling(75, 2) + resting(125, 3, 30.0, 5.0)
    assert detect_events(path, FPS, PITCH)["freekick"] == [0, 125]


def test_long_gap_splits_the_rest() -> None:
    path = resting(0, 1.5, 15.0, 8.0) + resting(100, 1.5, 15.0, 8.0)
    assert detect_events(path, FPS, PITCH)["freekick"] == []


def test_ball_lost_in_the_goal_without_a_kickoff_is_no_goal() -> None:
    path = into_goal(0, 0.0) + resting(25 * 30, 3, 15.0, 8.0)
    assert detect_events(path, FPS, PITCH)["goal"] == []


def test_ball_seen_again_right_away_is_no_goal() -> None:
    path = into_goal(0, 0.0) + rolling(26, 2) + kickoff(25 * 30)
    assert detect_events(path, FPS, PITCH)["goal"] == []


def test_confirmed_goal_line_at_the_ball_finds_the_goal() -> None:
    path = into_goal(0, 0.0) + kickoff(25 * 30)
    at_the_ball = [((0.0, 8.5), (0.0, 11.5))]
    assert detect_events(path, FPS, PITCH, at_the_ball)["goal"] == [24]
