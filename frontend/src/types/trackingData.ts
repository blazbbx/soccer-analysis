// 'goalkeeper': a person whose kit matched none of the three confirmed colors well enough (the
// worker's rejection class). It carries no team: the goalkeeper's side is not determined.
export type Team = 'home' | 'away' | 'referee' | 'goalkeeper';

export interface TrackingEntry {
  frame: number;
  player_id: number;
  team?: Team;
  x1: number;
  y1: number;
  x2: number;
  y2: number;
  tx?: number;
  ty?: number;
  // Filled in by the frontend smoothing (player/smoothing.ts), the JSON of the backend does not contain it: if these are present,
  // `tx`/`ty` is already the smoothed value, and the raw one stays here (for comparison, for measurements).
  rawTx?: number;
  rawTy?: number;
}

export interface BallEntry {
  frame: number;
  x1: number;
  y1: number;
  x2: number;
  y2: number;
  tx?: number;
  ty?: number;
  // As for the player: filled in by the frontend smoothing, `tx`/`ty` is then already the smoothed value.
  rawTx?: number;
  rawTy?: number;
}

export interface LabelData {
  goal?: number[];
  corner?: number[];
  freekick?: number[];
  highlight?: number[];
}

export interface TrackingDataResponse {
  videoFps: number;
  trackingData: TrackingEntry[];
  ballData?: BallEntry[];
  labelData: LabelData[];
}
