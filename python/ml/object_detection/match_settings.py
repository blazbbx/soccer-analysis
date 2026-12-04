from dataclasses import dataclass

# Football defaults, used for legacy messages that carry no `pitch` block.
_FOOTBALL_LENGTH_IN_METERS = 105.0
_FOOTBALL_WIDTH_IN_METERS = 68.0
_FOOTBALL_GOAL_WIDTH_IN_METERS = 7.32


@dataclass(frozen=True)
class PitchDimensions:
    """Real-world size of the pitch a match was played on, in metres.

    The minimap is expressed in these units, so a tracked position of
    (tx, ty) is a distance in metres from the top-left pitch corner.
    """

    length_in_meters: float
    width_in_meters: float
    goal_width_in_meters: float

    @classmethod
    def from_message(cls, pitch_payload: dict | None) -> "PitchDimensions":
        """Builds the dimensions from the `pitch` block of a video.process message.

        A missing block (or missing keys) falls back to a 105 x 68 m football
        pitch, so messages from before pitch types existed keep working.
        """
        pitch_payload = pitch_payload or {}
        return cls(
            length_in_meters=float(
                pitch_payload.get("lengthInMeters", _FOOTBALL_LENGTH_IN_METERS),
            ),
            width_in_meters=float(
                pitch_payload.get("widthInMeters", _FOOTBALL_WIDTH_IN_METERS),
            ),
            goal_width_in_meters=float(
                pitch_payload.get("goalWidthInMeters", _FOOTBALL_GOAL_WIDTH_IN_METERS),
            ),
        )
