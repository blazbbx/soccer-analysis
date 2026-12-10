import logging
import time

import numpy as np
import supervision as sv
from config import config
from object_detection.ball.ball_candidate_scorer import BALL_DIAMETER, MIN_PX_PER_M
from object_detection.ball.ball_path_points import BallPathPoint
from object_detection.minimap_calculator import MinimapCalculator
from object_detection.players.player_boxes import PlayerBoxes, foot_points

logger = logging.getLogger(__name__)


class TrackingOutputWriter:
    """
    Builds the output JSON the frontend reads via Match.trackingDataUrl.

    Boxes are in HLS video pixels, tx/ty in pitch meters.
    """

    def __init__(self, minimap: MinimapCalculator, video_info: sv.VideoInfo):
        self._minimap = minimap
        self._video_fps = video_info.fps
        self._frame_count = video_info.total_frames
        # Boxes are found on the full-size corrected frame but drawn over the HLS video.
        self._sx = config.HLS_OUTPUT_WIDTH / video_info.width
        self._sy = config.HLS_OUTPUT_HEIGHT / video_info.height
        logger.info(
            f"Bbox scale: corrected {video_info.width}x{video_info.height} "
            f"-> HLS {config.HLS_OUTPUT_WIDTH}x{config.HLS_OUTPUT_HEIGHT} "
            f"(x={self._sx:.3f}, y={self._sy:.3f})"
        )

    def write(
        self,
        players: PlayerBoxes,
        ball_path: list[BallPathPoint],
        events: dict[str, list[int]],
    ) -> dict:
        ball_by_frame = self._ball_rows_by_frame(ball_path)
        tracking_data: list[dict] = []
        ball_data: list[dict] = []
        t0 = time.perf_counter()
        for frame_index in range(0, self._frame_count, config.EMISSION_INTERVAL):
            tracking_data.extend(self._player_rows(players, frame_index))
            if frame_index in ball_by_frame:
                ball_data.append(ball_by_frame[frame_index])

        logger.info(
            f"Outputs written for {self._frame_count} frames "
            f"in {time.perf_counter() - t0:.1f}s. "
            f"player_rows={len(tracking_data)}, ball_rows={len(ball_data)}, "
            f"ball_path_frames={len(ball_path)}, events={events}"
        )
        return {
            "videoFps": round(self._video_fps, 3),
            "trackingData": tracking_data,
            "ballData": ball_data,
            "labelData": [events],
        }

    def _ball_rows_by_frame(self, path: list[BallPathPoint]) -> dict[int, dict]:
        if not path:
            return {}
        centers = np.array([[p.x, p.y] for p in path], dtype=np.float64)
        px_per_m = np.maximum(
            self._minimap.horizontal_pixels_per_meter_at(centers), MIN_PX_PER_M
        )
        halves = BALL_DIAMETER * px_per_m / 2.0
        rows: dict[int, dict] = {}
        for p, h in zip(path, halves.tolist(), strict=True):
            rows[p.frame_index] = {
                "frame": p.frame_index,
                "x1": round((p.x - h) * self._sx, 1),
                "y1": round((p.y - h) * self._sy, 1),
                "x2": round((p.x + h) * self._sx, 1),
                "y2": round((p.y + h) * self._sy, 1),
                "tx": round(p.tx, 2),
                "ty": round(p.ty, 2),
            }
        return rows

    def _player_rows(self, players: PlayerBoxes, frame_index: int) -> list[dict]:
        rows = players.rows_in_frame(frame_index)
        boxes = players.boxes[rows]
        if len(boxes) == 0:
            return []
        pitch_xy = self._minimap.pixels_to_meters(foot_points(boxes))
        return [
            {
                "frame": frame_index,
                "player_id": int(track_id),
                "team": str(team),
                "x1": round(float(x1) * self._sx, 1),
                "y1": round(float(y1) * self._sy, 1),
                "x2": round(float(x2) * self._sx, 1),
                "y2": round(float(y2) * self._sy, 1),
                "tx": round(float(tx), 2),
                "ty": round(float(ty), 2),
            }
            for (x1, y1, x2, y2), track_id, team, (tx, ty) in zip(
                boxes,
                players.track_ids[rows],
                players.teams[rows],
                pitch_xy,
                strict=True,
            )
        ]
