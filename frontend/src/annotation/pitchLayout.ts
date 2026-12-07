import { PITCH_CANVAS } from '../constants/pitch';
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

// Nagypálya (105 x 68); a pályaméret nélküli meccsek is ezt használják.
export const DEFAULT_PITCH_LAYOUT = pitchLayoutFor(FOOTBALL_PITCH);

export function pitchToCanvas(tx: number, ty: number, layout: PitchLayout = DEFAULT_PITCH_LAYOUT) {
  return {
    x: (tx - layout.view.x) * layout.pxPerMeter,
    y: (ty - layout.view.y) * layout.pxPerMeter,
  };
}
