import type { BallEntry, TrackingDataResponse, TrackingEntry } from '../types/trackingData';
import type { TickSource } from './playbackStore';
import { DEFAULT_SMOOTHING, smoothBallPositions, smoothPlayerPositions, type SmoothingOptions } from './smoothing';

// A tracking-adat és a lejátszó képkocka-számozásának maradék eltolása, az idővonal kezdetének (timelineStart) levonása
// UTÁN. A backend 0-alapú képkocka-indexet ad (video_processor.py: frame_idx), és a lejátszó idővonalán a 0. képkocka
// a timelineStart időnél jelenik meg; ezt a kettőt a mérés szerint a timelineStart levonása pontosan egymáshoz igazítja,
// így a maradék eltolás 0. Ha egy másik forrásnál mérés mást mutatna, itt javítható, egyetlen helyen.
export const FRAME_OFFSET = 0;

// Ha egy képkockán nincs detekció, az utolsó ismert játékos-állapotot tartjuk meg ennyi képkockáig.
export const PLAYER_HOLD_FRAMES = 5;

// A folytonos pozíciót (source = 'position') a böngésző mikroszekundumra kerekítve adja (például 5/30 s helyett
// 0,166666), ezért a floor előtt a hányadoshoz ennyi képkockányi tűrést adunk, hogy a kocka pontos elejét ne a
// megelőző képkockához rendeljük.
const POSITION_TOLERANCE_FRAMES = 1e-3;

// A tick idejéből a tracking-adat képkocka-indexe: (idő - az idővonal kezdete) * fps, majd
//   'frame':    a legközelebbi egész (a megjelenített képkocka pontos idejénél a kerekítés a helyes),
//   'position': az alsó egész rész (a pozíciónál a kép a nem későbbi legutóbbi képkocka; a kerekítés a kocka második
//               felében a következő képkockára mutatna, és a kép egy képkockával a tracking előtt járna).
export function timeToFrame(time: number, fps: number, timelineStart = 0, source: TickSource = 'frame'): number {
  if (!(fps > 0)) return 0;
  const frames = (time - timelineStart) * fps;
  const index = source === 'frame' ? Math.round(frames) : Math.floor(frames + POSITION_TOLERANCE_FRAMES);
  return Math.max(0, index + FRAME_OFFSET);
}

export interface PlayerLookup {
  readonly entry: TrackingEntry;
  // Hány képkockányira van a keresett képkockától (0 = pontos találat).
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
  // A játékosok és a labda `tx`/`ty` (2D) koordinátáinak simítása betöltéskor, egyszer (player/smoothing.ts).
  // A megadott szórás a játékosokra vonatkozik, a labda a sajátját kapja; `false` = mindkettő nyers.
  // A dobozt (x1..y2) nem érinti.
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
  // A labda saját, rövidebb szórást kap (BALL_SMOOTHING); a `smoothing: false` mindkét simítást kikapcsolja.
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
    // A követő rajzok a játékost a kiindulási képkockától távolabb is megtalálják (gap > 0 = halványítva).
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
