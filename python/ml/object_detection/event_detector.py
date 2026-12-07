import math

from config import config
from object_detection.ball.ball_path_points import BallPathPoint
from object_detection.match_settings import PitchDimensions


def detect_events(
    ball_path: list[BallPathPoint], fps: float, pitch: PitchDimensions
) -> dict[str, list[int]]:
    """The first frame of every free kick and corner; goals are not detected yet."""
    events: dict[str, list[int]] = {"goal": [], "corner": [], "freekick": []}
    corners = [
        (0.0, 0.0),
        (pitch.length_in_meters, 0.0),
        (pitch.length_in_meters, pitch.width_in_meters),
        (0.0, pitch.width_in_meters),
    ]
    for rest in _rests([p for p in ball_path if not p.filled], fps):
        near_corner = any(
            math.hypot(rest.tx - x, rest.ty - y) <= config.EVENT_CORNER_DISTANCE_METERS
            for x, y in corners
        )
        events["corner" if near_corner else "freekick"].append(rest.frame_index)
    return events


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
