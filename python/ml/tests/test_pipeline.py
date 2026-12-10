"""The worker from the queue message to the published result, with fakes."""

import json
import os
from pathlib import Path

import pytest

from object_detection.object_detection_pipeline import ObjectDetectionPipeline
from tests.fakes import (
    FakeMinio,
    FakeModelRegistry,
    FakeRabbit,
    write_rolling_ball_video,
)

WIDTH, HEIGHT = 640, 360


def message(**overrides: object) -> bytes:
    body = {
        "matchId": "m1",
        "bucketName": "raw-videos",
        "fileName": "m1.mp4",
        "homeTeamColor": "#ff0000",
        "awayTeamColor": "#0000ff",
        "refereeColor": "#ffff00",
        "corners": [
            {"x": 0, "y": 0},
            {"x": WIDTH, "y": 0},
            {"x": WIDTH, "y": HEIGHT},
            {"x": 0, "y": HEIGHT},
        ],
        "venue": "INDOOR",
        "pitch": {
            "type": "FUTSAL",
            "lengthInMeters": 40,
            "widthInMeters": 20,
            "goalWidthInMeters": 3,
        },
        "lens": {"model": "NONE"},
    }
    body.update(overrides)
    return json.dumps(body).encode()


@pytest.fixture(scope="module")
def video(tmp_path_factory: pytest.TempPathFactory) -> Path:
    return write_rolling_ball_video(
        tmp_path_factory.mktemp("video") / "match.mp4", WIDTH, HEIGHT
    )


def run(video: Path, body: bytes) -> tuple[FakeMinio, FakeRabbit]:
    minio, rabbit = FakeMinio(video), FakeRabbit()
    ObjectDetectionPipeline(minio, rabbit, FakeModelRegistry()).handle_message(body)
    return minio, rabbit


@pytest.fixture(scope="module")
def processed(video: Path) -> tuple[FakeMinio, FakeRabbit]:
    return run(video, message())


def test_success_publishes_the_tracking_url(processed) -> None:
    _, rabbit = processed
    assert len(rabbit.published) == 1
    sent = rabbit.published[0]
    assert sent["routing_key"] == "video.completed"
    assert sent["message"] == {
        "matchId": "m1",
        "trackingDataUrl": "http://minio/tracking-data/m1.json",
    }


def test_tracking_document_has_the_frontend_fields(processed) -> None:
    minio, _ = processed
    tracking = json.loads(minio.uploaded["m1.json"])
    assert tracking["videoFps"] == pytest.approx(25.0)
    assert tracking["trackingData"] == []
    assert set(tracking["labelData"][0]) == {"goal", "corner", "freekick"}


def test_ball_is_followed_on_the_pitch(processed) -> None:
    minio, _ = processed
    balls = json.loads(minio.uploaded["m1.json"])["ballData"]
    assert len(balls) > 50
    assert all(0 <= b["tx"] <= 40 and 0 <= b["ty"] <= 20 for b in balls)
    # The ball rolls left to right through the middle of the pitch.
    assert balls[0]["tx"] < balls[-1]["tx"]
    assert all(abs(b["ty"] - 10) < 1 for b in balls)


def test_downloaded_video_is_deleted(processed) -> None:
    minio, _ = processed
    assert not any(os.path.exists(p) for p in minio.downloaded_to)


def test_broken_message_publishes_an_error(video: Path) -> None:
    body = json.loads(message())
    del body["fileName"]
    _, rabbit = run(video, json.dumps(body).encode())
    sent = rabbit.published[0]["message"]
    assert sent["matchId"] == "m1"
    assert sent["status"] == "ERROR"
    assert "fileName" in sent["errorMessage"]


def test_unknown_venue_publishes_an_error(video: Path) -> None:
    _, rabbit = run(video, message(venue="BEACH"))
    sent = rabbit.published[0]["message"]
    assert sent["status"] == "ERROR"
    assert "BEACH" in sent["errorMessage"]


def test_empty_download_publishes_an_error(tmp_path: Path) -> None:
    empty = tmp_path / "empty.mp4"
    empty.write_bytes(b"")
    _, rabbit = run(empty, message())
    sent = rabbit.published[0]["message"]
    assert sent["status"] == "ERROR"
    assert "empty" in sent["errorMessage"]
