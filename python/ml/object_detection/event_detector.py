import math
from itertools import pairwise

from config import config
from object_detection.ball.ball_path_points import BallPathPoint
from object_detection.match_settings import PitchDimensions

GoalLine = tuple[tuple[float, float], tuple[float, float]]


def detect_events(
    ball_path: list[BallPathPoint],
    fps: float,
    pitch: PitchDimensions,
    goal_lines: list[GoalLine] | None = None,
) -> dict[str, list[int]]:
    """The first frame of every goal, corner and free kick."""
    goal_lines = _with_default_goal_lines(goal_lines or [], pitch)
    seen = [p for p in ball_path if not p.filled]
    events: dict[str, list[int]] = {"goal": [], "corner": [], "freekick": []}
    corners = [
        (0.0, 0.0),
        (pitch.length_in_meters, 0.0),
        (pitch.length_in_meters, pitch.width_in_meters),
        (0.0, pitch.width_in_meters),
    ]
    center = (pitch.length_in_meters / 2, pitch.width_in_meters / 2)
    for rest in _rests(seen, fps):
        if any(
            _distance(rest, corner) <= config.EVENT_CORNER_DISTANCE_METERS
            for corner in corners
        ):
            events["corner"].append(rest.frame_index)
        elif _distance(rest, center) <= config.EVENT_KICKOFF_DISTANCE_METERS:
            goal = _goal_before(rest, seen, fps, goal_lines)
            if goal is not None:
                events["goal"].append(goal.frame_index)
        else:
            events["freekick"].append(rest.frame_index)
    return events


def _goal_before(
    kickoff: BallPathPoint,
    seen: list[BallPathPoint],
    fps: float,
    goal_lines: list[GoalLine],
) -> BallPathPoint | None:
    """Where the ball was last lost at a goal line before the kickoff, if anywhere."""
    earliest = kickoff.frame_index - config.EVENT_GOAL_KICKOFF_WITHIN_SECONDS * fps
    lost_frames = config.EVENT_GOAL_LOST_SECONDS * fps
    goal = None
    for p, after in pairwise(seen):
        if after.frame_index > kickoff.frame_index:
            break
        if p.frame_index < earliest or after.frame_index - p.frame_index < lost_frames:
            continue
        if any(
            _distance_to_line(p, a, b) <= config.EVENT_GOAL_DISTANCE_METERS
            for a, b in goal_lines
        ):
            goal = p
    return goal


def _with_default_goal_lines(
    goal_lines: list[GoalLine], pitch: PitchDimensions
) -> list[GoalLine]:
    """The confirmed goal lines, plus the default one on a short side without one."""
    middle = pitch.length_in_meters / 2
    lines = list(goal_lines)
    for default in _default_goal_lines(pitch):
        on_left = default[0][0] < middle
        if not any((_middle_x(line) < middle) == on_left for line in goal_lines):
            lines.append(default)
    return lines


def _middle_x(line: GoalLine) -> float:
    return (line[0][0] + line[1][0]) / 2


def _default_goal_lines(pitch: PitchDimensions) -> list[GoalLine]:
    half = pitch.goal_width_in_meters / 2
    middle = pitch.width_in_meters / 2
    return [
        ((0.0, middle - half), (0.0, middle + half)),
        (
            (pitch.length_in_meters, middle - half),
            (pitch.length_in_meters, middle + half),
        ),
    ]


def _distance(p: BallPathPoint, point: tuple[float, float]) -> float:
    return math.hypot(p.tx - point[0], p.ty - point[1])


def _distance_to_line(
    p: BallPathPoint, a: tuple[float, float], b: tuple[float, float]
) -> float:
    dx, dy = b[0] - a[0], b[1] - a[1]
    length_squared = dx * dx + dy * dy
    if length_squared == 0:
        return _distance(p, a)
    share = ((p.tx - a[0]) * dx + (p.ty - a[1]) * dy) / length_squared
    share = min(max(share, 0.0), 1.0)
    return _distance(p, (a[0] + share * dx, a[1] + share * dy))


def _rests(seen: list[BallPathPoint], fps: float) -> list[BallPathPoint]:
    """Where each rest of at least EVENT_REST_SECONDS starts."""
    min_frames = config.EVENT_REST_SECONDS * fps
    max_gap = config.EVENT_REST_MAX_GAP_SECONDS * fps
    rests = []
    start = last = None
    for p in seen:
        if (
            start is not None
            and p.frame_index - last.frame_index <= max_gap
            and math.hypot(p.tx - start.tx, p.ty - start.ty)
            <= config.EVENT_REST_RADIUS_METERS
        ):
            last = p
            continue
        if start is not None and last.frame_index - start.frame_index >= min_frames:
            rests.append(start)
        start = last = p
    if start is not None and last.frame_index - start.frame_index >= min_frames:
        rests.append(start)
    return rests
