from dataclasses import dataclass
from typing import Literal

from soccer_shared.lens_correction import LensCorrection

# Used when the message has no pitch.
_FOOTBALL_LENGTH_IN_METERS = 105.0
_FOOTBALL_WIDTH_IN_METERS = 68.0
_FOOTBALL_GOAL_WIDTH_IN_METERS = 7.32


@dataclass(frozen=True)
class PitchDimensions:
    """Real-world size of the pitch, in meters."""

    length_in_meters: float
    width_in_meters: float
    goal_width_in_meters: float

    @classmethod
    def from_message(cls, pitch_payload: dict | None) -> "PitchDimensions":
        pitch_payload = pitch_payload or {}
        return cls(
            length_in_meters=float(
                pitch_payload.get("lengthInMeters", _FOOTBALL_LENGTH_IN_METERS)
            ),
            width_in_meters=float(
                pitch_payload.get("widthInMeters", _FOOTBALL_WIDTH_IN_METERS)
            ),
            goal_width_in_meters=float(
                pitch_payload.get("goalWidthInMeters", _FOOTBALL_GOAL_WIDTH_IN_METERS)
            ),
        )


VENUES = ("INDOOR", "OUTDOOR")


@dataclass(frozen=True)
class MatchSettings:
    match_id: str
    corners: list[tuple[int, int]]
    home_color: str
    away_color: str
    referee_color: str
    venue: Literal["INDOOR", "OUTDOOR"]
    pitch: PitchDimensions
    lens_correction: LensCorrection
    goal_posts: list[tuple[tuple[int, int], tuple[int, int]]]

    @classmethod
    def from_message(cls, message: dict) -> "MatchSettings":
        """Venue defaults to OUTDOOR, the pitch to a football pitch."""
        match_id = message.get("matchId", "UNKNOWN")

        venue = message.get("venue") or "OUTDOOR"
        if venue not in VENUES:
            msg = f"Unknown venue {venue!r} for matchId={match_id}"
            raise ValueError(msg)

        return cls(
            match_id=match_id,
            corners=[(int(c["x"]), int(c["y"])) for c in message["corners"]],
            home_color=cls._require_color(message, "homeTeamColor", match_id),
            away_color=cls._require_color(message, "awayTeamColor", match_id),
            referee_color=cls._require_color(message, "refereeColor", match_id),
            venue=venue,
            pitch=PitchDimensions.from_message(message.get("pitch")),
            lens_correction=LensCorrection.from_message(message.get("lens")),
            goal_posts=cls._goal_posts(message.get("goals") or []),
        )

    @staticmethod
    def _goal_posts(goals: list[dict]) -> list[tuple[tuple[int, int], tuple[int, int]]]:
        posts = []
        for goal in goals:
            corners = goal.get("corners") or []
            if len(corners) != 4:
                continue
            left, right = corners[2], corners[3]
            if None in (left.get("x"), left.get("y"), right.get("x"), right.get("y")):
                continue
            posts.append(
                ((int(left["x"]), int(left["y"])), (int(right["x"]), int(right["y"])))
            )
        return posts

    @staticmethod
    def _require_color(message: dict, key: str, match_id: str) -> str:
        value = message.get(key)
        if not value:
            msg = f"Missing '{key}' in the message for matchId={match_id}"
            raise ValueError(msg)
        return value
