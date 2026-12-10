import numpy as np
import supervision as sv

from object_detection.ball.ball_path_points import BallPathPoint
from object_detection.players.player_boxes import PlayerBoxes
from object_detection.tracking_output_writer import TrackingOutputWriter
from tests.factories import player_box


def test_writer_rows(pitch):
    players = PlayerBoxes(
        frame_indices=np.array([0, 1]),
        track_ids=np.array([7, 7]),
        boxes=np.array([player_box(100, 200), player_box(102, 200)], dtype=np.float32),
        teams=np.array(["away", "away"]),
    )
    ball = [
        BallPathPoint(0, 300.0, 250.0, 31.234, 24.567, False),
        BallPathPoint(1, 304.0, 250.0, 31.6, 24.6, True),
    ]
    info = sv.VideoInfo(width=1280, height=720, fps=25, total_frames=2)

    out = TrackingOutputWriter(pitch, info).write(players, ball, {"goal": []})

    assert set(out) == {"videoFps", "trackingData", "ballData", "labelData"}
    assert len(out["trackingData"]) == 2
    for row in out["trackingData"]:
        assert set(row) == {
            "frame",
            "player_id",
            "team",
            "x1",
            "y1",
            "x2",
            "y2",
            "tx",
            "ty",
        }
        assert row["team"] == "away"
        assert row["player_id"] == 7
    assert out["ballData"][0]["tx"] == 31.23
    assert out["ballData"][0]["ty"] == 24.57
    assert np.isclose(out["ballData"][1]["tx"], 31.6)


def test_rows_hold_plain_python_numbers(pitch):
    ball = [BallPathPoint(0, 300.0, 250.0, 31.2, 24.5, False)]
    info = sv.VideoInfo(width=1280, height=720, fps=25, total_frames=1)
    empty = PlayerBoxes(
        np.zeros(0, int),
        np.zeros(0, int),
        np.zeros((0, 4), np.float32),
        np.zeros(0, str),
    )
    row = TrackingOutputWriter(pitch, info).write(empty, ball, {})["ballData"][0]
    assert all(type(row[key]) is float for key in ("x1", "y1", "x2", "y2", "tx", "ty"))
