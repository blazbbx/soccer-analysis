import type { BallEntry, TrackingDataResponse, TrackingEntry } from '../types/trackingData';
import type { TickSource } from './playbackStore';
import { DEFAULT_SMOOTHING, smoothBallPositions, smoothPlayerPositions, type SmoothingOptions } from './smoothing';

// The residual offset between the frame numbering of the tracking data and that of the player, AFTER subtracting the start
// of the timeline (timelineStart). The backend gives a 0-based frame index (video_processor.py: frame_idx), and on the
// timeline of the player frame 0 appears at the time timelineStart; by the measurement subtracting timelineStart aligns the
// two exactly, so the residual offset is 0. If a measurement on another source showed something else, it can be corrected
// here, in a single place.
export const FRAME_OFFSET = 0;

// If there is no detection on a frame, we keep the last known player state for this many frames.
export const PLAYER_HOLD_FRAMES = 5;

// The continuous position (source = 'position') is given by the browser rounded to microseconds (for example 0.166666 instead of 5/30 s),
// so before the floor we give the quotient this many frames of tolerance, so that the exact start of a frame is not assigned
// to the preceding frame.
const POSITION_TOLERANCE_FRAMES = 1e-3;

// The frame index of the tracking data from the time of the tick: (time - the start of the timeline) * fps, then
//   'frame':    the nearest integer (for the exact time of a displayed frame rounding is the correct one),
//   'position': the integer part (for a position the image is the latest frame not later than it; rounding in the second
//               half of a frame would point to the next frame, and the image would be one frame ahead of the tracking).
export function timeToFrame(time: number, fps: number, timelineStart = 0, source: TickSource = 'frame'): number {
  if (!(fps > 0)) return 0;
  const frames = (time - timelineStart) * fps;
  const index = source === 'frame' ? Math.round(frames) : Math.floor(frames + POSITION_TOLERANCE_FRAMES);
  return Math.max(0, index + FRAME_OFFSET);
}

export interface PlayerLookup {
  readonly entry: TrackingEntry;
  // How many frames away it is from the frame being looked for (0 = exact hit).
  readonly gap: number;
}

export interface TrackingStore {
  readonly fps: number;

  playersAt(frame: number): readonly TrackingEntry[];
  ballAt(frame: number): BallEntry | undefined;
  findPlayer(frame: number, playerId: number, tolerance: number): PlayerLookup | null;
}

type TrackingSource = Pick<TrackingDataResponse, 'videoFps' | 'trackingData' | 'ballData'>;

const NO_PLAYERS: readonly TrackingEntry[] = [];

export const EMPTY_TRACKING_STORE: TrackingStore = {
  fps: 0,
  playersAt: () => NO_PLAYERS,
  ballAt: () => undefined,
  findPlayer: () => null,
};

export interface TrackingStoreOptions {
  // Smoothing the `tx`/`ty` (2D) coordinates of the players and the ball on loading, once (player/smoothing.ts).
  // The given standard deviation applies to the players, the ball gets its own; `false` = both raw.
  // It does not affect the box (x1..y2).
  readonly smoothing?: SmoothingOptions | false;
}

export function createTrackingStore(data: TrackingSource, options: TrackingStoreOptions = {}): TrackingStore {
  const smoothing = options.smoothing === undefined ? DEFAULT_SMOOTHING : options.smoothing;
  const trackingData = smoothing ? smoothPlayerPositions(data.trackingData, data.videoFps, smoothing) : data.trackingData;

  const players = new Map<number, TrackingEntry[]>();
  for (const entry of trackingData) {
    const bucket = players.get(entry.frame);
    if (bucket) bucket.push(entry);
    else players.set(entry.frame, [entry]);
  }

  const balls = new Map<number, BallEntry>();
  // The ball gets its own, shorter standard deviation (BALL_SMOOTHING); `smoothing: false` switches off both smoothings.
  const ballData = smoothing ? smoothBallPositions(data.ballData ?? [], data.videoFps) : (data.ballData ?? []);
  for (const entry of ballData) balls.set(entry.frame, entry);

  const playerIn = (frame: number, playerId: number) =>
    players.get(frame)?.find((entry) => entry.player_id === playerId);

  return {
    fps: data.videoFps,
    playersAt(frame) {
      for (let back = 0; back <= PLAYER_HOLD_FRAMES; back++) {
        const entries = players.get(frame - back);
        if (entries) return entries;
      }
      return NO_PLAYERS;
    },
    ballAt: (frame) => balls.get(frame),
    // The following drawings find the player even farther from the starting frame (gap > 0 = faded).
    findPlayer(frame, playerId, tolerance) {
      for (let gap = 0; gap <= tolerance; gap++) {
        const ahead = playerIn(frame + gap, playerId);
        if (ahead) return { entry: ahead, gap };
        if (gap > 0) {
          const behind = playerIn(frame - gap, playerId);
          if (behind) return { entry: behind, gap };
        }
      }
      return null;
    },
  };
}
