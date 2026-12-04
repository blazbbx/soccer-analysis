import type { AnchoredDrawing } from '../../types/drawings';
import { TRACKING_GAP_TOLERANCE } from '../../types/drawings';
import type { TrackingFrameMap } from '../../pages/matches/hooks/VideoEdit/useTrackingData';
import { drawPenPath, drawArrow, drawCircle } from '../canvasDrawing';
import { findPlayerEntry } from './anchoredRenderer';

import { pitchViewBox, type PitchDimensions } from '../pitchDimensions';

export function pitchToCanvas(
  tx: number,
  ty: number,
  canvasWidth: number,
  canvasHeight: number,
  pitch: PitchDimensions,
): { x: number; y: number } {
  const viewBox = pitchViewBox(pitch);
  return {
    x: (tx - viewBox.x) / viewBox.width * canvasWidth,
    y: (ty - viewBox.y) / viewBox.height * canvasHeight,
  };
}

export function renderPitchAnchoredDrawings(
  ctx: CanvasRenderingContext2D,
  drawings: AnchoredDrawing[],
  canvasWidth: number,
  canvasHeight: number,
  currentFrame: number,
  frameMap: TrackingFrameMap,
  pitch: PitchDimensions,
): void {
  for (const drawing of drawings) {
    const result = findPlayerEntry(frameMap, currentFrame, drawing.playerId, TRACKING_GAP_TOLERANCE);
    if (!result) continue;

    const { entry, gap } = result;
    if (entry.tx == null || entry.ty == null) continue;

    const { x: cx, y: cy } = pitchToCanvas(entry.tx, entry.ty, canvasWidth, canvasHeight, pitch);

    const pixelPoints = drawing.points.map((p) => ({
      x: cx + p.dx * canvasWidth,
      y: cy + p.dy * canvasHeight,
    }));

    ctx.globalAlpha = gap > 0 ? 0.4 : 1.0;

    if (drawing.tool === 'pen') {
      drawPenPath(ctx, pixelPoints, drawing.color);
    } else if (drawing.tool === 'arrow' && pixelPoints.length >= 2) {
      drawArrow(ctx, pixelPoints[0], pixelPoints[pixelPoints.length - 1], drawing.color);
    } else if (drawing.tool === 'circle' && pixelPoints.length >= 2) {
      drawCircle(ctx, pixelPoints[0], pixelPoints[1], drawing.color);
    }

    ctx.globalAlpha = 1.0;
  }
}
