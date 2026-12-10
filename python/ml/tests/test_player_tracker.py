import numpy as np

from object_detection.players.player_tracker import PlayerTracker
from tests.factories import player_box


def run(polygon, frames, fps=25.0):
    """frames: one list of (box, confidence, team) per frame."""
    tracker = PlayerTracker(fps, polygon)
    for i, dets in enumerate(frames):
        boxes = np.array([d[0] for d in dets], dtype=np.float64).reshape(-1, 4)
        confs = np.array([d[1] for d in dets], dtype=np.float64)
        tracker.update(i, boxes, confs, [d[2] for d in dets])
    return tracker.finish()


def rows_of_track(boxes, track_id):
    return np.flatnonzero(boxes.track_ids == track_id)


def only_track(boxes):
    assert boxes.track_count() == 1
    return rows_of_track(boxes, boxes.track_ids[0])


def walker(n, step_px=2.0, y=250.0, missing=(), conf=0.9, team="home"):
    return [
        [] if i in missing else [(player_box(100 + step_px * i, y), conf, team)]
        for i in range(n)
    ]


def test_one_walker_one_track(polygon):
    boxes = run(polygon, walker(50))
    assert len(only_track(boxes)) == 50
    assert set(boxes.teams) == {"home"}


def test_short_gap_kept_and_filled(polygon):
    boxes = run(polygon, walker(80, step_px=0.0, missing=range(20, 40)))
    assert len(only_track(boxes)) == 80
    assert set(range(20, 40)) <= set(boxes.frame_indices)


def test_gap_longer_than_buffer_gives_new_id(polygon):
    boxes = run(polygon, walker(100, step_px=0.0, missing=range(20, 60)))
    assert boxes.track_count() == 2


def test_weak_detection_starts_nothing(polygon):
    assert len(run(polygon, walker(20, conf=0.30))) == 0


def test_weak_detection_continues_a_track(polygon):
    frames = walker(20) + [
        [(player_box(140 + 2.0 * i, 250), 0.15, "home")] for i in range(10)
    ]
    boxes = run(polygon, frames)
    assert len(only_track(boxes)) == 30


def test_off_pitch_ignored(polygon):
    frames = [[(player_box(500, 600), 0.9, "home")] for _ in range(20)]
    assert len(run(polygon, frames)) == 0


def test_teams_kept_per_box(polygon):
    frames = walker(10) + [[(player_box(120, 250), 0.9, "referee")]] + walker(20)[11:]
    teams = list(run(polygon, frames).teams)
    assert teams[10] == "referee"
    assert teams.count("home") == 19


def test_filled_box_takes_team_before_gap(polygon):
    frames = [
        []
        if 10 <= i < 15
        else [(player_box(100, 250), 0.9, "home" if i < 10 else "away")]
        for i in range(30)
    ]
    boxes = run(polygon, frames)
    in_gap = (boxes.frame_indices >= 10) & (boxes.frame_indices < 15)
    assert in_gap.sum() == 5
    assert set(boxes.teams[in_gap]) == {"home"}


def test_crossing_players_keep_ids(polygon):
    frames = []
    for i in range(60):
        frames.append(
            [
                (player_box(300 + 2 * i, 200), 0.9, "home"),
                (player_box(420 - 2 * i, 215), 0.9, "away"),
            ]
        )
    boxes = run(polygon, frames)
    assert boxes.track_count() == 2
    for track_id in np.unique(boxes.track_ids):
        rows = rows_of_track(boxes, track_id)
        xs = (boxes.boxes[rows, 0] + boxes.boxes[rows, 2]) / 2
        steps = np.diff(xs)
        assert np.all(steps > 0) or np.all(steps < 0)


def test_tracker_no_detections(polygon):
    assert len(run(polygon, [[] for _ in range(30)])) == 0


def test_long_gap_not_filled(polygon):
    boxes = run(polygon, walker(100, step_px=0.0, missing=range(20, 60)))
    assert not set(boxes.frame_indices) & set(range(20, 60))


def test_rows_in_frame(polygon):
    frames = [
        [(player_box(100, 250), 0.9, "home"), (player_box(400, 250), 0.9, "away")]
        for _ in range(10)
    ]
    boxes = run(polygon, frames)
    rows = boxes.rows_in_frame(4)
    assert list(boxes.frame_indices[rows]) == [4, 4]
    assert len(boxes.frame_indices[boxes.rows_in_frame(99)]) == 0
