import { PITCH_CANVAS, PX_PER_METER } from '../constants/pitch';
import { FOOTBALL_PITCH, pitchViewBox, type PitchDimensions } from '../utils/pitchDimensions';

// A 2D nézet logikai felbontása egy adott pályára. A vászon szélessége fix,
// a magassága a pálya (plusz margó) arányát követi.
export interface PitchLayout {
  readonly pitch: PitchDimensions;
  readonly view: { readonly x: number; readonly y: number; readonly w: number; readonly h: number };
  readonly pxPerMeter: number;
  readonly width: number;
  readonly height: number;
}

export function pitchLayoutFor(pitch: PitchDimensions): PitchLayout {
  const box = pitchViewBox(pitch);
  const pxPerMeter = PITCH_CANVAS.width / box.width;
  return {
    pitch,
    view: { x: box.x, y: box.y, w: box.width, h: box.height },
    pxPerMeter,
    width: PITCH_CANVAS.width,
    height: Math.round(box.height * pxPerMeter),
  };
}

// The size of a player or ball marker in canvas pixels. The canvas has the same width for every pitch, so a smaller pitch is
// drawn at more pixels per metre. A marker sized in pitch metres would grow with it and cover a small-sided pitch,
// so the marker is sized at the scale of the full-size pitch instead: the same share of the picture on every pitch.
export function markerPx(metresOnFullPitch: number): number {
  return metresOnFullPitch * PX_PER_METER;
}

// Nagypálya (105 x 68); a pályaméret nélküli meccsek is ezt használják.
export const DEFAULT_PITCH_LAYOUT = pitchLayoutFor(FOOTBALL_PITCH);

export function pitchToCanvas(tx: number, ty: number, layout: PitchLayout = DEFAULT_PITCH_LAYOUT) {
  return {
    x: (tx - layout.view.x) * layout.pxPerMeter,
    y: (ty - layout.view.y) * layout.pxPerMeter,
  };
}
