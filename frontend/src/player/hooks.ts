import { useContext, useSyncExternalStore } from 'react';
import type { FrameSnapshot, FrameSnapshotSource } from './frameSnapshot';
import type { PlaybackCommands, PlaybackState, PlaybackStore } from './playbackStore';
import { PlayerContext, type PlayerContextValue } from './playerContext';
import { quantizeTime } from './quantizeTime';

function usePlayerContext(): PlayerContextValue {
  const ctx = useContext(PlayerContext);
  if (!ctx) throw new Error('A player hookok a PlayerProvideren belül használhatók');
  return ctx;
}

export const usePlaybackStore = (): PlaybackStore => usePlayerContext().playback;

// The commands have to be called as methods (playback.play()), destructuring loses `this`.
export const usePlaybackCommands = (): PlaybackCommands => usePlayerContext().playback;

export const useFrameSnapshotSource = (): FrameSnapshotSource => usePlayerContext().snapshots;

export function usePlaybackState(): PlaybackState {
  const { playback } = usePlayerContext();
  return useSyncExternalStore(playback.subscribeState, playback.getState);
}

// The playback time. resolution = 0: it re-renders at every displayed frame; if larger
// (seconds), only when the value crosses a step.
export function useMediaTime(resolution = 0): number {
  const { playback } = usePlayerContext();
  return useSyncExternalStore(playback.subscribeFrame, () =>
    quantizeTime(playback.getLastTickTime(), resolution),
  );
}


export function useFrameSnapshot(): FrameSnapshot {
  const { snapshots } = usePlayerContext();
  return useSyncExternalStore(snapshots.subscribe, snapshots.getSnapshot);
}
