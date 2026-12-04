import React, { forwardRef, useImperativeHandle, useRef, useEffect, useState } from 'react';
import { useVideoPlayback } from '../../../../context/VideoPlayerContext';
import { useRecording } from '../../../../context/RecordingContext';
import { useRecordingPitchDrawing } from '../../hooks/VideoEdit/useRecordingPitchDrawing';
import { useRecordingPitchFollowDrawing } from '../../hooks/VideoEdit/useRecordingPitchFollowDrawing';
import { renderPitchFrame, type TeamColors } from '../../../../utils/renderers/pitchRenderer';
import { renderStaticDrawings } from '../../../../utils/renderers/staticRenderer';
import { renderPitchAnchoredDrawings } from '../../../../utils/renderers/pitchAnchoredRenderer';
import { getPlaceholderImage, pitchViewBox, type PitchDimensions } from '../../../../utils/pitchDimensions';
import type { StaticDrawing, AnchoredDrawing } from '../../../../types/drawings';
import type { BallFrameMap, TrackingFrameMap } from '../../hooks/VideoEdit/useTrackingData';

export interface PitchCanvasHandle {
  canvasElement: HTMLCanvasElement | null;
}

interface PitchCanvasProps {
  frameMap: TrackingFrameMap;
  ballMap: BallFrameMap;
  videoFps: number;
  teamColors?: TeamColors;
  pitch: PitchDimensions;
}

// Fixed recording width; the height follows the pitch view box ratio (pitch plus
// margin), so it matches the on-screen 2D view.
const REC_W = 1280;

export const PitchCanvas = forwardRef<PitchCanvasHandle, PitchCanvasProps>(
  ({ frameMap, ballMap, videoFps, teamColors, pitch }, ref) => {
    const viewBox = pitchViewBox(pitch);
    const recordingHeight = Math.round(REC_W * viewBox.height / viewBox.width);
    const bgRef         = useRef<HTMLCanvasElement>(null);
    const staticRef     = useRef<HTMLCanvasElement>(null);
    const anchorRef     = useRef<HTMLCanvasElement>(null);
    const compositorRef = useRef<HTMLCanvasElement>(null);

    const { currentTime } = useVideoPlayback();
    const { isRecording, drawings } = useRecording();

    useRecordingPitchDrawing(staticRef);
    useRecordingPitchFollowDrawing(anchorRef, frameMap, videoFps, pitch);

    // The placeholder image loads asynchronously; redraw the background once it is ready.
    const [placeholderLoadCount, setPlaceholderLoadCount] = useState(0);
    useEffect(() => {
      const placeholder = getPlaceholderImage(pitch);
      if (placeholder.complete) return;
      const handleLoad = () => setPlaceholderLoadCount((count) => count + 1);
      placeholder.addEventListener('load', handleLoad);
      return () => placeholder.removeEventListener('load', handleLoad);
    }, [pitch]);

    useImperativeHandle(ref, () => ({
      get canvasElement() { return compositorRef.current; },
    }));

    // Size all canvases whenever the pitch shape changes
    useEffect(() => {
      for (const r of [bgRef, staticRef, anchorRef, compositorRef]) {
        const c = r.current;
        if (c) { c.width = REC_W; c.height = recordingHeight; }
      }
    }, [recordingHeight]);

    // Redraw pitch background whenever video position changes
    useEffect(() => {
      const canvas = bgRef.current;
      if (!canvas) return;
      const ctx = canvas.getContext('2d');
      if (!ctx) return;
      const currentFrame = videoFps > 0 ? Math.round(currentTime * videoFps) + 1 : 1;
      const entries = frameMap.get(currentFrame) ?? [];
      const ballEntry = ballMap.get(currentFrame);
      ctx.clearRect(0, 0, canvas.width, canvas.height);
      renderPitchFrame(ctx, canvas.width, canvas.height, entries, ballEntry, teamColors, pitch);
    }, [currentTime, videoFps, frameMap, ballMap, teamColors, pitch, placeholderLoadCount, recordingHeight]);

    // Re-render pitch static drawings whenever drawings state changes
    const pitchStatic = drawings.filter(
      (d): d is StaticDrawing => d.type === 'static' && d.view === 'pitch'
    );
    useEffect(() => {
      const canvas = staticRef.current;
      const ctx = canvas?.getContext('2d');
      if (!ctx || !canvas) return;
      ctx.clearRect(0, 0, canvas.width, canvas.height);
      if (pitchStatic.length > 0) {
        renderStaticDrawings(ctx, pitchStatic, canvas.width, canvas.height);
      }
    // eslint-disable-next-line react-hooks/exhaustive-deps
    }, [drawings]);

    // Re-render pitch anchored drawings on every frame change so they track the player
    const pitchAnchored = drawings.filter(
      (d): d is AnchoredDrawing => d.type === 'anchored' && d.view === 'pitch'
    );
    useEffect(() => {
      const canvas = anchorRef.current;
      const ctx = canvas?.getContext('2d');
      if (!ctx || !canvas) return;
      ctx.clearRect(0, 0, canvas.width, canvas.height);
      if (pitchAnchored.length > 0) {
        const currentFrame = videoFps > 0 ? Math.round(currentTime * videoFps) + 1 : 1;
        renderPitchAnchoredDrawings(ctx, pitchAnchored, canvas.width, canvas.height, currentFrame, frameMap, pitch);
      }
    }, [drawings, currentTime, videoFps, frameMap, pitch]);

    // Composite all layers into the exposed canvas while recording
    useEffect(() => {
      if (!isRecording) return;
      let rafId: number;
      const loop = () => {
        const comp   = compositorRef.current;
        const bg     = bgRef.current;
        const st     = staticRef.current;
        const an     = anchorRef.current;
        if (comp && bg && st && an) {
          const ctx = comp.getContext('2d');
          if (ctx) {
            ctx.clearRect(0, 0, comp.width, comp.height);
            ctx.drawImage(bg, 0, 0);
            ctx.drawImage(st, 0, 0);
            ctx.drawImage(an, 0, 0);
          }
        }
        rafId = requestAnimationFrame(loop);
      };
      rafId = requestAnimationFrame(loop);
      return () => cancelAnimationFrame(rafId);
    }, [isRecording]);

    const hidden: React.CSSProperties = { display: 'none' };
    return (
      <>
        <canvas ref={bgRef}         style={hidden} />
        <canvas ref={staticRef}     style={hidden} />
        <canvas ref={anchorRef}     style={hidden} />
        <canvas ref={compositorRef} style={hidden} />
      </>
    );
  }
);
