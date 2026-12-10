import type { BallEntry, TrackingEntry } from '../types/trackingData';
import type { FrameClock, FrameTick } from './playbackStore';
import { EMPTY_TRACKING_STORE, timeToFrame, type TrackingStore } from './trackingStore';

export interface FrameSnapshot {
  readonly mediaTime: number;
  readonly frame: number;
  readonly players: readonly TrackingEntry[];
  readonly ball: BallEntry | undefined;
}

export const EMPTY_SNAPSHOT: FrameSnapshot = {
  mediaTime: 0,
  frame: 0,
  players: [],
  ball: undefined,
};

// A tick előtti állapot: a 0. képkockánál, az idővonal kezdetének ismerete nélkül.
const EMPTY_TICK: FrameTick = { mediaTime: 0, source: 'position', timelineStart: 0 };

export function buildSnapshot(tick: FrameTick, tracking: TrackingStore): FrameSnapshot {
  const frame = timeToFrame(tick.mediaTime, tracking.fps, tick.timelineStart, tick.source);
  return {
    mediaTime: tick.mediaTime,
    frame,
    players: tracking.playersAt(frame),
    ball: tracking.ballAt(frame),
  };
}

export interface FrameSnapshotSource {
  subscribe(cb: () => void): () => void;
  getSnapshot(): FrameSnapshot;
  getTracking(): TrackingStore;
  setTracking(tracking: TrackingStore): void;
  dispose(): void;
}

// Tick-enként egyetlen közös pillanatkép (D3): minden nézet ugyanazt a képkockát látja.
export function createFrameSnapshotSource(
  clock: FrameClock,
  initialTracking: TrackingStore = EMPTY_TRACKING_STORE,
): FrameSnapshotSource {
  let tracking = initialTracking;
  let snapshot: FrameSnapshot = EMPTY_SNAPSHOT;
  let lastTick = EMPTY_TICK;
  const listeners = new Set<() => void>();

  const publish = (tick: FrameTick) => {
    lastTick = tick;
    snapshot = buildSnapshot(tick, tracking);
    for (const listener of [...listeners]) listener();
  };

  const unsubscribeClock = clock.subscribeFrame(publish);

  return {
    subscribe(cb) {
      listeners.add(cb);
      return () => {
        listeners.delete(cb);
      };
    },
    getSnapshot: () => snapshot,
    getTracking: () => tracking,
    setTracking(next) {
      tracking = next;
      publish(lastTick);
    },
    dispose() {
      unsubscribeClock();
      listeners.clear();
    },
  };
}
