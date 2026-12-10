from dataclasses import dataclass
from itertools import pairwise

import numpy as np


@dataclass(frozen=True)
class PlayerBoxes:
    """Every tracked player box of the video, sorted by frame and track."""

    frame_indices: np.ndarray
    track_ids: np.ndarray
    boxes: np.ndarray  # N rows, 4 cols: x1, y1, x2, y2
    teams: np.ndarray  # "home", "away" or "referee"

    def __len__(self) -> int:
        return len(self.frame_indices)

    def track_count(self) -> int:
        return len(np.unique(self.track_ids))

    def rows_in_frame(self, frame_index: int) -> slice:
        start = np.searchsorted(self.frame_indices, frame_index, side="left")
        end = np.searchsorted(self.frame_indices, frame_index, side="right")
        return slice(int(start), int(end))


def foot_points(boxes: np.ndarray) -> np.ndarray:
    """Bottom centers of player boxes."""
    return np.stack([(boxes[:, 0] + boxes[:, 2]) / 2.0, boxes[:, 3]], axis=1)


def fill_gaps(players: PlayerBoxes, max_gap_frames: int) -> PlayerBoxes:
    """Adds boxes where a track went unseen bellow `max_gap_frames'."""
    frame_indices = [players.frame_indices]
    track_ids = [players.track_ids]
    boxes = [players.boxes]
    teams = [players.teams]
    by_track = np.lexsort((players.frame_indices, players.track_ids))
    for before, after in pairwise(by_track):
        if players.track_ids[before] != players.track_ids[after]:
            continue
        start, end = players.frame_indices[before], players.frame_indices[after]
        missing = end - start - 1
        if missing == 0 or missing > max_gap_frames:
            continue
        frames = np.arange(start + 1, end)
        share = ((frames - start) / (end - start))[:, None]
        frame_indices.append(frames)
        track_ids.append(np.full(missing, players.track_ids[before]))
        boxes.append((1 - share) * players.boxes[before] + share * players.boxes[after])
        teams.append(np.full(missing, players.teams[before]))
    return sorted_boxes(
        np.concatenate(frame_indices),
        np.concatenate(track_ids),
        np.concatenate(boxes).astype(np.float32),
        np.concatenate(teams),
    )


def sorted_boxes(
    frame_indices: np.ndarray,
    track_ids: np.ndarray,
    boxes: np.ndarray,
    teams: np.ndarray,
) -> PlayerBoxes:
    order = np.lexsort((track_ids, frame_indices))
    return PlayerBoxes(
        frame_indices[order], track_ids[order], boxes[order], teams[order]
    )
