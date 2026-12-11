import { describe, expect, it } from 'vitest';
import { PITCH_CANVAS, PITCH_VIEW, PLAYER_RADIUS, PX_PER_METER } from '../constants/pitch';
import type { TrackingEntry } from '../types/trackingData';
import { PITCH_GEOMETRY, VIDEO_GEOMETRY, createPitchGeometry, pickPlayer, pitchToCanvas } from './viewGeometry';
import { DEFAULT_PITCH_LAYOUT, pitchLayoutFor } from './pitchLayout';
import { FOOTBALL_PITCH } from '../utils/pitchDimensions';

const box = (id: number, x1: number, y1: number, x2: number, y2: number): TrackingEntry => ({
  frame: 0,
  player_id: id,
  x1,
  y1,
  x2,
  y2,
});

const onPitch = (id: number, tx: number, ty: number): TrackingEntry => ({ ...box(id, 0, 0, 1, 1), tx, ty });

describe('videó-nézet geometria', () => {
  it('a horgony a doboz közepe', () => {
    expect(VIDEO_GEOMETRY.anchorOf(box(1, 100, 200, 140, 280))).toEqual({ x: 120, y: 240 });
  });

  it('a találat a dobozon belül igaz, kívül hamis', () => {
    const p = box(1, 100, 200, 140, 280);
    expect(VIDEO_GEOMETRY.contains(p, 120, 240)).toBe(true);
    expect(VIDEO_GEOMETRY.contains(p, 99, 240)).toBe(false);
  });
});

describe('pálya-nézet geometria', () => {
  it('a pálya origója a margó utáni pixelre esik, 12 px/méter', () => {
    expect(pitchToCanvas(0, 0)).toEqual({
      x: -PITCH_VIEW.x * PX_PER_METER,
      y: -PITCH_VIEW.y * PX_PER_METER,
    });
    expect(pitchToCanvas(10, 0).x - pitchToCanvas(0, 0).x).toBe(10 * PX_PER_METER);
  });

  it('a pálya tx/ty nélküli játékost nem horgonyoz', () => {
    expect(PITCH_GEOMETRY.anchorOf(box(1, 0, 0, 1, 1))).toBeNull();
  });

  it('a találat a jelölő sugarán belül igaz', () => {
    const p = onPitch(1, 50, 30);
    const c = pitchToCanvas(50, 30);
    expect(PITCH_GEOMETRY.contains(p, c.x + PLAYER_RADIUS * PX_PER_METER, c.y)).toBe(true);
    expect(PITCH_GEOMETRY.contains(p, c.x + 200, c.y)).toBe(false);
  });

  it('a találati sugár kispályán is ugyanakkora a vásznon, mint nagypályán', () => {
    const geometry = createPitchGeometry(
      pitchLayoutFor({ ...FOOTBALL_PITCH, lengthInMeters: 40, widthInMeters: 20, isFootball: false }),
    );
    const p = onPitch(1, 20, 10);
    const c = geometry.anchorOf(p)!;
    const hitRadius = 2 * PLAYER_RADIUS * PX_PER_METER;
    expect(geometry.contains(p, c.x + hitRadius - 1, c.y)).toBe(true);
    expect(geometry.contains(p, c.x + hitRadius + 1, c.y)).toBe(false);
  });

  it('a nagypálya elrendezése a régi fix vászonnal egyezik', () => {
    expect(DEFAULT_PITCH_LAYOUT.width).toBe(PITCH_CANVAS.width);
    expect(DEFAULT_PITCH_LAYOUT.height).toBe(PITCH_CANVAS.height);
    expect(DEFAULT_PITCH_LAYOUT.pxPerMeter).toBe(PX_PER_METER);
  });

  it('kisebb pályánál a vászon a pálya arányát követi, és a tx/ty a pálya méterében értendő', () => {
    const layout = pitchLayoutFor({ ...FOOTBALL_PITCH, lengthInMeters: 40, widthInMeters: 20, isFootball: false });
    const geometry = createPitchGeometry(layout);
    expect(geometry.width).toBe(PITCH_CANVAS.width);
    expect(geometry.height).toBe(Math.round(PITCH_CANVAS.width * 24 / 46));
    const farCorner = geometry.anchorOf(onPitch(1, 40, 20))!;
    expect(farCorner.x).toBeCloseTo(PITCH_CANVAS.width * 43 / 46);
    expect(farCorner.y).toBeCloseTo(layout.pxPerMeter * 22);
  });
});

describe('pickPlayer', () => {
  it('átfedő dobozoknál a kisebb területű nyer (D7)', () => {
    const large = box(1, 100, 100, 200, 300);
    const small = box(2, 130, 150, 160, 220);
    expect(pickPlayer([large, small], VIDEO_GEOMETRY, 140, 180)?.player_id).toBe(2);
    expect(pickPlayer([small, large], VIDEO_GEOMETRY, 140, 180)?.player_id).toBe(2);
  });

  it('csak azt találja el, amelyik tartalmazza a pontot', () => {
    const a = box(1, 0, 0, 10, 10);
    const b = box(2, 100, 100, 110, 110);
    expect(pickPlayer([a, b], VIDEO_GEOMETRY, 105, 105)?.player_id).toBe(2);
    expect(pickPlayer([a, b], VIDEO_GEOMETRY, 50, 50)).toBeNull();
  });

  it('a pályán egyenlő területnél a középponthoz közelebbi nyer', () => {
    const near = onPitch(1, 50, 30);
    const far = onPitch(2, 51.5, 30);
    const c = pitchToCanvas(50.2, 30);
    expect(pickPlayer([far, near], PITCH_GEOMETRY, c.x, c.y)?.player_id).toBe(1);
  });

  it('üres listánál null', () => {
    expect(pickPlayer([], VIDEO_GEOMETRY, 5, 5)).toBeNull();
  });
});
