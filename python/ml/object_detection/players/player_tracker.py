import cv2
import numpy as np
import supervision as sv
from config import config
from object_detection.players.player_boxes import (
    PlayerBoxes,
    fill_gaps,
    foot_points,
    sorted_boxes,
)


class PlayerTracker:
    """ByteTrack on the players whose feet are on the pitch."""

    def __init__(self, fps: float, pitch_polygon: np.ndarray) -> None:
        self.pitch_polygon = np.asarray(pitch_polygon, dtype=np.float32).reshape(
            -1, 1, 2
        )
        self.buffer_frames = round(config.PLAYER_TRACK_BUFFER_SECONDS * fps)
        # lost_track_buffer gets scaled by frame_rate / 30, so frame_rate stays default.
        self.byte_track = sv.ByteTrack(
            track_activation_threshold=config.PLAYER_CONFIDENCE,
            lost_track_buffer=self.buffer_frames,
        )
        # One (frame indices, track ids, boxes, teams) group of arrays per frame.
        self.frames: list[tuple[np.ndarray, np.ndarray, np.ndarray, np.ndarray]] = []

    def update(
        self,
        frame_index: int,
        boxes: np.ndarray,
        confidences: np.ndarray,
        teams: list[str],
    ) -> None:
        on_pitch = np.array(
            [
                cv2.pointPolygonTest(self.pitch_polygon, (float(x), float(y)), False)
                >= 0
                for x, y in foot_points(boxes)
            ],
            dtype=bool,
        )
        detections = sv.Detections(
            xyxy=boxes[on_pitch],
            confidence=confidences[on_pitch],
            class_id=np.zeros(int(on_pitch.sum()), dtype=int),
            data={"team": np.array(teams, dtype=object)[on_pitch]},
        )
        tracked = self.byte_track.update_with_detections(detections)
        if len(tracked) == 0:  # an empty result comes back without the team data
            return
        self.frames.append(
            (
                np.full(len(tracked), frame_index, dtype=np.int32),
                tracked.tracker_id.astype(np.int32),
                tracked.xyxy.astype(np.float32),
                tracked.data["team"].astype(str),
            )
        )

    def finish(self) -> PlayerBoxes:
        """Every box of every track, with the short gaps filled."""
        if not self.frames:
            empty = np.zeros(0, dtype=np.int32)
            return PlayerBoxes(
                empty, empty, np.zeros((0, 4), np.float32), np.zeros(0, str)
            )
        frame_indices, track_ids, boxes, teams = (
            np.concatenate(column) for column in zip(*self.frames, strict=True)
        )
        seen = sorted_boxes(frame_indices, track_ids, boxes, teams)
        return fill_gaps(seen, self.buffer_frames)
