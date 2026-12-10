import pytest
from soccer_shared.lens_correction import FisheyeLensCorrection, NoLensCorrection

from object_detection.match_settings import MatchSettings, PitchDimensions


def message(goals=None):
    body = {
        "matchId": "m1",
        "homeTeamColor": "#ffffff",
        "awayTeamColor": "#000000",
        "refereeColor": "#ffff00",
        "corners": [
            {"x": 0, "y": 0},
            {"x": 100, "y": 0},
            {"x": 100, "y": 50},
            {"x": 0, "y": 50},
        ],
    }
    if goals is not None:
        body["goals"] = goals
    return body


def corner(x, y):
    return {"x": x, "y": y, "source": "confirmed"}


def test_goal_posts_are_the_bottom_corners():
    goal = {"corners": [corner(10, 20), corner(30, 20), corner(11, 40), corner(29, 40)]}
    assert MatchSettings.from_message(message([goal])).goal_posts == [
        ((11, 40), (29, 40))
    ]


def test_goal_without_its_bottom_corners_is_skipped():
    goal = {
        "corners": [
            corner(10, 20),
            corner(30, 20),
            {"x": None, "y": None, "source": "needs_manual_review"},
            corner(29, 40),
        ]
    }
    assert MatchSettings.from_message(message([goal])).goal_posts == []


def test_no_goals_in_the_message():
    assert MatchSettings.from_message(message()).goal_posts == []
    assert MatchSettings.from_message(message([])).goal_posts == []


def test_missing_settings_mean_an_outdoor_football_pitch_and_the_old_fisheye() -> None:
    settings = MatchSettings.from_message(message())
    assert settings.venue == "OUTDOOR"
    assert (settings.pitch.length_in_meters, settings.pitch.width_in_meters) == (
        105,
        68,
    )
    assert isinstance(settings.lens_correction, FisheyeLensCorrection)


def test_settings_from_the_message_are_used() -> None:
    body = message() | {
        "venue": "INDOOR",
        "pitch": {"lengthInMeters": 40, "widthInMeters": 20, "goalWidthInMeters": 3},
        "lens": {"model": "NONE"},
    }
    settings = MatchSettings.from_message(body)
    assert settings.venue == "INDOOR"
    assert settings.pitch == PitchDimensions(40, 20, 3)
    assert isinstance(settings.lens_correction, NoLensCorrection)


def test_unknown_venue_is_rejected() -> None:
    with pytest.raises(ValueError, match="BEACH"):
        MatchSettings.from_message(message() | {"venue": "BEACH"})


def test_missing_team_color_is_rejected() -> None:
    body = message()
    del body["refereeColor"]
    with pytest.raises(ValueError, match="refereeColor"):
        MatchSettings.from_message(body)
