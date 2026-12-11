import { describe, expect, it } from 'vitest';
import { BALL_RADIUS, PLAYER_RADIUS, PX_PER_METER } from '../constants/pitch';
import type { FrameSnapshot } from '../player/frameSnapshot';
import { FOOTBALL_PITCH } from '../utils/pitchDimensions';
import { DEFAULT_PITCH_LAYOUT, pitchLayoutFor } from './pitchLayout';
import { renderPitchActors } from './pitchScene';

const SMALL_SIDED_PITCH = { ...FOOTBALL_PITCH, lengthInMeters: 40, widthInMeters: 20, isFootball: false };

const snapshot: FrameSnapshot = {
  mediaTime: 0,
  frame: 0,
  players: [{ frame: 0, player_id: 7, team: 'home', x1: 0, y1: 0, x2: 1, y2: 1, tx: 10, ty: 5 }],
  ball: { frame: 0, x1: 0, y1: 0, x2: 1, y2: 1, tx: 12, ty: 6 },
};

// Records what renderPitchActors draws: the radius of every circle and the width of every outline.
function drawnCircles(layout: ReturnType<typeof pitchLayoutFor>) {
  const radii: number[] = [];
  const outlineWidths: number[] = [];
  let lineWidth = 0;
  const ctx = {
    get lineWidth() {
      return lineWidth;
    },
    set lineWidth(value: number) {
      lineWidth = value;
    },
    beginPath: () => {},
    arc: (_x: number, _y: number, radius: number) => radii.push(radius),
    fill: () => {},
    stroke: () => outlineWidths.push(lineWidth),
    fillText: () => {},
  } as unknown as CanvasRenderingContext2D;
  renderPitchActors(ctx, snapshot, layout);
  return { radii, outlineWidths };
}

describe('játékos- és labdajelölő mérete a pálya-nézetben', () => {
  it('nagypályán a jelölő a régi, 12 px/méteres méret', () => {
    const { radii } = drawnCircles(DEFAULT_PITCH_LAYOUT);
    expect(radii).toEqual([PLAYER_RADIUS * PX_PER_METER, BALL_RADIUS * PX_PER_METER]);
  });

  it('kispályán a jelölő mérete a vásznon ugyanakkora, nem nő a pályával', () => {
    const smallSided = drawnCircles(pitchLayoutFor(SMALL_SIDED_PITCH));
    const football = drawnCircles(DEFAULT_PITCH_LAYOUT);
    expect(smallSided.radii).toEqual(football.radii);
    expect(smallSided.outlineWidths).toEqual(football.outlineWidths);
  });
});
