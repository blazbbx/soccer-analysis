import cv2
import numpy as np

from object_detection.detectors import PlayerDetections
from object_detection.frame_analysis_pass import FrameAnalysisPass
from object_detection.match_settings import MatchSettings
from object_detection.motion.background_model import RollingBackgroundModel
from object_detection.motion.motion_blob_finder import MotionBlobFinder
from object_detection.observation_store import ObservationStore

GREY = 100
NO_PLAYERS = np.zeros((0, 4), dtype=np.float32)


def scene(ball_gap=None):
    """A grey frame with a 30x30 player square, the 4x4 ball ball_gap px right of it."""
    frame = np.full((200, 400, 3), GREY, dtype=np.uint8)
    frame[100:130, 100:130] = 200
    if ball_gap is not None:
        x = 130 + ball_gap
        frame[110:114, x : x + 4] = 255
    return frame


def find(frame, player_boxes=NO_PLAYERS):
    background = np.full_like(frame, GREY)
    empty = scene()
    return MotionBlobFinder(2560).find(frame, empty, empty, background, player_boxes)


def test_isolated_ball_found():
    blobs = find(scene(ball_gap=20))
    assert len(blobs) == 1
    assert (
        abs(blobs[0].center_x - 151.5) <= 1.5 and abs(blobs[0].center_y - 111.5) <= 1.5
    )


def test_ball_touching_player_rejected():
    assert find(scene(ball_gap=3)) == []


def test_head_zone_blob_rejected():
    person = np.array(
        [[140, 105, 170, 185]], dtype=np.float32
    )  # the ball is in its top half
    assert find(scene(ball_gap=20), person) == []


def test_background_is_uint8():
    model = RollingBackgroundModel(25)
    model.add(0, np.full((8, 8, 3), 7, dtype=np.uint8))
    background = model.background(0)
    assert background.dtype == np.uint8 and background[0, 0, 0] == 7


class _NoDetections:
    detects_referees = False

    def detect(self, frame):
        return PlayerDetections(NO_PLAYERS, np.zeros(0, np.float32), np.zeros(0, bool))


class _BallDetector:
    def detect(self, frame):
        return []


class _Registry:
    def player_detector_for(self, venue):
        return _NoDetections()

    def ball_detector(self):
        return _BallDetector()


def test_clip_shorter_than_window(tmp_path):
    video = tmp_path / "short.avi"
    writer = cv2.VideoWriter(
        str(video), cv2.VideoWriter_fourcc(*"MJPG"), 25, (400, 200)
    )
    for i in range(10):
        writer.write(scene(ball_gap=20 + i))
    writer.release()
    settings = MatchSettings.from_message(
        {
            "matchId": "short",
            "homeTeamColor": "#ff0000",
            "awayTeamColor": "#0000ff",
            "refereeColor": "#ffff00",
            "venue": "OUTDOOR",
            "lens": {"model": "NONE"},
            "corners": [
                {"x": 0, "y": 0},
                {"x": 400, "y": 0},
                {"x": 400, "y": 200},
                {"x": 0, "y": 200},
            ],
        }
    )
    store = ObservationStore(tmp_path)
    FrameAnalysisPass(settings, _Registry(), store).run(video)
    assert store.frame_count == 10
