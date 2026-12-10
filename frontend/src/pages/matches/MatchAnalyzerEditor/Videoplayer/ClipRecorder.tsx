import { useEffect, useRef } from 'react';
import { PITCH_CANVAS } from '../../../../constants/pitch';
import { VIDEO_VIEW } from '../../../../constants/video';
import { useRecording } from '../../../../context/RecordingContext';
import { useViewMode } from '../../../../context/ViewModeContext';
import { useMediaRecorder } from '../../hooks/VideoEdit/useMediaRecorder';
import type { RecordingSurfaceHandle } from './recordingSurface';

interface ClipRecorderProps {
  videoSurface: React.RefObject<RecordingSurfaceHandle | null>;
  pitchSurface: React.RefObject<RecordingSurfaceHandle | null>;
  videoFps: number;
}

// The size of the output frame does not change during the recording; the pitch view fits into it proportionally.
const FRAME = VIDEO_VIEW;
// The backend keys this colour out to transparent (clip_renderer: colorkey 0xFF00FF).
const CHROMA_KEY = '#FF00FF';
const PITCH_FILL = '#1a6b1a';

// During the recording it puts the layers of the active view onto a hidden canvas, which the MediaRecorder records.
export function ClipRecorder({ videoSurface, pitchSurface, videoFps }: ClipRecorderProps) {
  const compositorRef = useRef<HTMLCanvasElement>(null);
  const { isRecording } = useRecording();
  const { viewMode } = useViewMode();
  const viewModeRef = useRef(viewMode);

  useEffect(() => {
    viewModeRef.current = viewMode;
  }, [viewMode]);

  useMediaRecorder(compositorRef, videoFps);

  useEffect(() => {
    if (!isRecording) return;
    const ctx = compositorRef.current?.getContext('2d');
    if (!ctx) return;

    let frameHandle = 0;
    const compose = () => {
      if (viewModeRef.current === 'video') {
        const content = videoSurface.current?.contentCanvas;
        ctx.fillStyle = CHROMA_KEY;
        ctx.fillRect(0, 0, FRAME.width, FRAME.height);
        if (content) ctx.drawImage(content, 0, 0, FRAME.width, FRAME.height);
      } else {
        const scene = pitchSurface.current?.sceneCanvas;
        const content = pitchSurface.current?.contentCanvas;
        ctx.fillStyle = PITCH_FILL;
        ctx.fillRect(0, 0, FRAME.width, FRAME.height);

        // The size of the pitch view depends on the pitch of the match, so we read it from the canvas.
        const sceneW = scene?.width || PITCH_CANVAS.width;
        const sceneH = scene?.height || PITCH_CANVAS.height;
        const scale = Math.min(FRAME.width / sceneW, FRAME.height / sceneH);
        const w = sceneW * scale;
        const h = sceneH * scale;
        const x = (FRAME.width - w) / 2;
        const y = (FRAME.height - h) / 2;
        if (scene) ctx.drawImage(scene, x, y, w, h);
        if (content) ctx.drawImage(content, x, y, w, h);
      }
      frameHandle = requestAnimationFrame(compose);
    };
    frameHandle = requestAnimationFrame(compose);
    return () => cancelAnimationFrame(frameHandle);
  }, [isRecording, videoSurface, pitchSurface]);

  return <canvas ref={compositorRef} width={FRAME.width} height={FRAME.height} style={{ display: 'none' }} />;
}
