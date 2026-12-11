import type { BallEntry, TrackingEntry } from '../types/trackingData';

// Smoothing of the player points and the ball of the 2D view. The backend projects the bottom centre of the box onto the
// pitch frame by frame, without smoothing, so the points jitter (the ~0.5 px noise of the box is magnified by the perspective).
//
// Method: per track (`player_id`), a Gaussian-weighted FIRST-ORDER local fit. In every detected frame we fit a line to the
// surrounding points (with Gaussian weights, by the frame distance), and take the value of the line at the place
// of the frame.
//  - The data is produced offline, the whole track is available, so the filter looks forward and backward (non-causal): it does not lag.
//  - The weight depends on the actual frame distance, not on the sample index, so it handles the missing frames without a separate
//    interpolation.
//  - The first-order fit (as opposed to a plain weighted average) is unbiased for uniform motion, at the edge of the track
//    too: a plain average would pull towards the inside of the track because of the one-sided window.
//  - It does NOT average between ids: a different `player_id` is a different track. The id switches of the tracker (new id = new track) thus do not smooth
//    together; the point disappears and reappears then (that needs a separate solution, it is not the job of the smoothing).
//
// The parameter is given in seconds so that it means the same at another fps (or another EMISSION_INTERVAL).

export interface SmoothingOptions {
  // The standard deviation of the Gaussian kernel in seconds. Larger = smoother, but it also rounds off the real changes of direction more.
  readonly sigmaSeconds: number;
}

// The default is the student's decision (2026-11-06): on the real recording, in playback, 0.25 s looked smooth. By the
// measurement (with a local script, which is not part of this repository) the reduction of the per-frame noise saturates
// already at about 0.10 s, above that the price of the smoothing grows: the median displacement of the points 0.12 (0.10 s)
// → 0.21 units (0.25 s), and the turns are rounded off more. If the motion seems sluggish, it can be made sharper with a
// smaller value.
export const DEFAULT_SMOOTHING: SmoothingOptions = { sigmaSeconds: 0.25 };

// The ball gets a shorter standard deviation: at a kick its direction changes suddenly, which a larger standard deviation
// rounds off. The 0.10 s is the value measured on the players, where the noise reduction has already saturated; it was not
// verified on ball data, because the detection rarely returned the ball.
export const BALL_SMOOTHING: SmoothingOptions = { sigmaSeconds: 0.1 };

// The half-width of the window is a multiple of the standard deviation: beyond this the Gaussian weight (e^-4.5 ≈ 1%) is negligible.
const REACH_IN_SIGMAS = 3;

// The threshold for the degeneration of the fit (a single point in the window): in that case we fall back to the weighted average.
const DEGENERATE_RATIO = 1e-9;

interface Series {
  // In ascending order by frame.
  readonly rows: number[]; // the indices of the original array
  readonly frames: number[];
  readonly xs: number[];
  readonly ys: number[];
}

// What the smoothing uses from an entry: the part common to the player and the ball.
type Positioned = Pick<TrackingEntry, 'frame' | 'tx' | 'ty' | 'rawTx' | 'rawTy'>;

function hasPosition(entry: Positioned): boolean {
  return (
    typeof entry.tx === 'number' &&
    typeof entry.ty === 'number' &&
    Number.isFinite(entry.tx) &&
    Number.isFinite(entry.ty)
  );
}

function toSeries(entries: readonly Positioned[], indices: number[]): Series {
  indices.sort((a, b) => entries[a].frame - entries[b].frame);
  return {
    rows: indices,
    frames: indices.map((i) => entries[i].frame),
    xs: indices.map((i) => entries[i].tx as number),
    ys: indices.map((i) => entries[i].ty as number),
  };
}

function groupByTrack(entries: readonly TrackingEntry[]): Series[] {
  const byId = new Map<number, number[]>();
  entries.forEach((entry, index) => {
    if (entry.player_id < 0 || !hasPosition(entry)) return;
    const bucket = byId.get(entry.player_id);
    if (bucket) bucket.push(index);
    else byId.set(entry.player_id, [index]);
  });
  return [...byId.values()].map((indices) => toSeries(entries, indices));
}

// The values of the Gaussian kernel for whole frame distances (the frame indices are integers), so that exp() is not needed at every point.
function gaussianKernel(sigmaFrames: number, reach: number): Float64Array {
  const kernel = new Float64Array(reach + 1);
  for (let d = 0; d <= reach; d++) kernel[d] = Math.exp(-(d * d) / (2 * sigmaFrames * sigmaFrames));
  return kernel;
}

function smoothSeries(series: Series, sigmaFrames: number): { xs: Float64Array; ys: Float64Array } {
  const { frames, xs, ys } = series;
  const n = frames.length;
  const outX = new Float64Array(n);
  const outY = new Float64Array(n);
  const reach = Math.max(1, Math.ceil(REACH_IN_SIGMAS * sigmaFrames));
  const kernel = gaussianKernel(sigmaFrames, reach);

  let lo = 0;
  let hi = 0;
  for (let i = 0; i < n; i++) {
    const center = frames[i];
    while (frames[lo] < center - reach) lo++;
    while (hi < n && frames[hi] <= center + reach) hi++;

    // Weighted least squares: v ≈ a + b·d, where d = the frame offset from the centre. `a` is the result.
    let s0 = 0;
    let s1 = 0;
    let s2 = 0;
    let tx0 = 0;
    let tx1 = 0;
    let ty0 = 0;
    let ty1 = 0;
    for (let j = lo; j < hi; j++) {
      const d = frames[j] - center;
      const w = kernel[Math.abs(d)];
      const wd = w * d;
      s0 += w;
      s1 += wd;
      s2 += wd * d;
      tx0 += w * xs[j];
      tx1 += wd * xs[j];
      ty0 += w * ys[j];
      ty1 += wd * ys[j];
    }

    const det = s0 * s2 - s1 * s1;
    if (det > DEGENERATE_RATIO * s0 * s2) {
      outX[i] = (s2 * tx0 - s1 * tx1) / det;
      outY[i] = (s2 * ty0 - s1 * ty1) / det;
    } else {
      // A single point in the window: there is nothing to fit, the weighted average is the point itself.
      outX[i] = tx0 / s0;
      outY[i] = ty0 / s0;
    }
  }
  return { xs: outX, ys: outY };
}

function applySmoothing<T extends Positioned>(
  entries: readonly T[],
  tracks: readonly Series[],
  sigmaFrames: number,
): readonly T[] {
  const result: T[] = entries.slice();
  for (const series of tracks) {
    const smoothed = smoothSeries(series, sigmaFrames);
    series.rows.forEach((row, k) => {
      const original = entries[row];
      result[row] = {
        ...original,
        tx: smoothed.xs[k],
        ty: smoothed.ys[k],
        rawTx: original.tx,
        rawTy: original.ty,
      };
    });
  }
  return result;
}

// The result has the same length and order as the input. A row without `tx`/`ty` or without an id (player_id < 0) passes through
// unchanged (the same object); on a smoothed row the raw value stays in `rawTx`/`rawTy`, the box
// (x1..y2) and the other fields are untouched. It does not modify the input.
export function smoothPlayerPositions(
  entries: readonly TrackingEntry[],
  fps: number,
  options: SmoothingOptions = DEFAULT_SMOOTHING,
): readonly TrackingEntry[] {
  if (!(fps > 0) || !(options.sigmaSeconds > 0)) return entries;
  return applySmoothing(entries, groupByTrack(entries), options.sigmaSeconds * fps);
}

// The same for the ball. The ball has no identifier, so the whole ball series is a single track: the points within the window (3 standard deviations)
// affect each other, the farther ones do not. It does not fill in the missing frames.
export function smoothBallPositions(
  entries: readonly BallEntry[],
  fps: number,
  options: SmoothingOptions = BALL_SMOOTHING,
): readonly BallEntry[] {
  if (!(fps > 0) || !(options.sigmaSeconds > 0)) return entries;
  const located = entries.flatMap((entry, index) => (hasPosition(entry) ? [index] : []));
  return applySmoothing(entries, [toSeries(entries, located)], options.sigmaSeconds * fps);
}
