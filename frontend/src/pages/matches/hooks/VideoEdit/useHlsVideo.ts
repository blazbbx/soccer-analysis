import Hls from "hls.js";
import { useEffect } from "react";
import { usePlaybackStore } from "../../../../player/hooks";
import { getApiBaseUrl } from "../../../../api/apiBase";

/**
 * The match response gives the stream as an API path ("/api/matches/<id>/hls/playlist.m3u8?token=..."):
 * the backend signs the segments, the bucket itself is private. Absolute URLs (clips) pass unchanged.
 */
const resolveStreamUrl = (url: string) => (url.startsWith("/") ? `${getApiBaseUrl()}${url}` : url);

export const useHlsVideo = (videoRef: React.RefObject<HTMLVideoElement | null>, videoUrl: string) => {
  const playback = usePlaybackStore();

  useEffect(() => {
    const video = videoRef.current;
    if (!video) return;
    playback.attach(video);
    return () => playback.attach(null);
  }, [playback, videoRef]);

  useEffect(() => {
    const video = videoRef.current;
    if (!video || !videoUrl) return;
    playback.reportError(null);
    let hls: Hls | undefined;
    const src = resolveStreamUrl(videoUrl);

    if (Hls.isSupported()) {
      hls = new Hls();
      hls.on(Hls.Events.ERROR, (_event, data) => {
        if (data.fatal) playback.reportError(new Error(`HLS ${data.type}: ${data.details}`));
      });
      hls.loadSource(src);
      hls.attachMedia(video);
    } else if (video.canPlayType('application/vnd.apple.mpegurl')) {
      video.src = src;
    }
    return () => hls?.destroy();
  }, [videoUrl, videoRef, playback]);
};
