import { useRef } from 'react';
import { useHlsVideo } from '../../hooks/VideoEdit/useHlsVideo';
import { useRecordDataCollector } from '../../hooks/VideoEdit/useRecordDataCollector';

interface HlsVideoProps {
  videoUrl: string;
}

export const HlsVideo = ({ videoUrl }: HlsVideoProps) => {
  const videoRef = useRef<HTMLVideoElement>(null);

  useHlsVideo(videoRef, videoUrl);
  useRecordDataCollector(videoRef);

  return (
    <video
      ref={videoRef}
      style={{
        position: 'absolute',
        top: 0,
        left: 0,
        width: '100%',
        height: '100%',
        pointerEvents: 'none',
      }}
    />
  );
};
