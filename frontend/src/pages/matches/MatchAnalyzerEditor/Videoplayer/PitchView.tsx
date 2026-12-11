import { forwardRef, useEffect, useImperativeHandle, useMemo, useRef, useState } from 'react';
import { Box } from '@mui/material';
import { AnnotationLayer, type AnnotationLayerHandle } from '../../../../annotation/AnnotationLayer';
import { renderPitchActors, renderPitchBackground, type TeamColors } from '../../../../annotation/pitchScene';
import { pitchLayoutFor } from '../../../../annotation/pitchLayout';
import { createPitchGeometry } from '../../../../annotation/viewGeometry';
import { getPlaceholderImage, type PitchDimensions } from '../../../../utils/pitchDimensions';
import { useFrameSnapshotSource } from '../../../../player/hooks';
import type { RecordingSurfaceHandle } from './recordingSurface';

interface PitchViewProps {
  teamColors?: TeamColors;
  pitch: PitchDimensions;
}

// The 2D view: the scene (pitch, players) and the Annotation layer live at the same resolution (fitted to the pitch of the match),
// the recording also reads this directly.
export const PitchView = forwardRef<RecordingSurfaceHandle, PitchViewProps>(({ teamColors, pitch }, ref) => {
  const snapshots = useFrameSnapshotSource();
  const layout = useMemo(() => pitchLayoutFor(pitch), [pitch]);
  const geometry = useMemo(() => createPitchGeometry(layout), [layout]);

  // A pályatípus képe aszinkron töltődik be; betöltés után újrarajzoljuk a hátteret.
  const [placeholderLoads, setPlaceholderLoads] = useState(0);
  useEffect(() => {
    if (pitch.isFootball) return;
    const placeholder = getPlaceholderImage(pitch);
    if (placeholder.complete) return;
    const handleLoad = () => setPlaceholderLoads((count) => count + 1);
    placeholder.addEventListener('load', handleLoad);
    return () => placeholder.removeEventListener('load', handleLoad);
  }, [pitch]);

  const sceneRef = useRef<HTMLCanvasElement>(null);
  const layerRef = useRef<AnnotationLayerHandle>(null);

  useImperativeHandle(
    ref,
    () => ({
      get sceneCanvas() { return sceneRef.current; },
      get contentCanvas() { return layerRef.current?.contentCanvas ?? null; },
    }),
    [],
  );

  useEffect(() => {
    const ctx = sceneRef.current?.getContext('2d');
    if (!ctx) return;

    const background = document.createElement('canvas');
    background.width = layout.width;
    background.height = layout.height;
    const backgroundCtx = background.getContext('2d');
    if (!backgroundCtx) return;
    renderPitchBackground(backgroundCtx, layout);

    const draw = () => {
      ctx.drawImage(background, 0, 0);
      renderPitchActors(ctx, snapshots.getSnapshot(), layout, teamColors);
    };
    draw();
    return snapshots.subscribe(draw);
  }, [snapshots, teamColors, layout, placeholderLoads]);

  return (
    <Box
      sx={{
        position: 'relative',
        width: '100%',
        aspectRatio: `${layout.width} / ${layout.height}`,
        bgcolor: '#1a6b1a',
        overflow: 'hidden',
      }}
    >
      <canvas
        ref={sceneRef}
        width={layout.width}
        height={layout.height}
        style={{ position: 'absolute', top: 0, left: 0, width: '100%', height: '100%' }}
      />
      <AnnotationLayer ref={layerRef} view="pitch" geometry={geometry} />
    </Box>
  );
});
