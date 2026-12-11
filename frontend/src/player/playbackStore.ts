// The time of the tick can be of two kinds, and so switching to a frame asks for two kinds of rounding (trackingStore.timeToFrame):
//   'frame'    the exact time of a displayed frame (requestVideoFrameCallback `mediaTime`), the nearest frame;
//   'position' a continuous playback position (seek, first frame, polling fallback, timeupdate), which can also
//              be inside a frame; the displayed image is the latest frame not later than the position.
export type TickSource = 'frame' | 'position';

export interface FrameTick {
  readonly mediaTime: number;
  readonly source: TickSource;
  // The start of the timeline: the time of the first frame on the timeline of the player (see captureTimelineStart).
  readonly timelineStart: number;
}

export interface FrameClock {
  subscribeFrame(cb: (tick: FrameTick) => void): () => void;
}

export interface PlaybackState {
  readonly isPlaying: boolean;
  readonly rate: number;
  readonly volume: number;
  readonly duration: number;
  readonly isBuffering: boolean;
  readonly error: Error | null;
}

export interface PlaybackCommands {
  play(): void;
  pause(): void;
  seek(t: number): void;
  skip(dt: number): void;
  setRate(rate: number): void;
  setVolume(volume: number): void;
}

export interface VideoLike extends EventTarget {
  currentTime: number;
  readonly buffered: { readonly length: number; start(index: number): number };
  readonly duration: number;
  readonly paused: boolean;
  playbackRate: number;
  volume: number;
  play(): Promise<void>;
  pause(): void;
  requestVideoFrameCallback?(
    callback: (now: number, metadata: { mediaTime: number }) => void,
  ): number;
  cancelVideoFrameCallback?(handle: number): void;
}

export interface PlaybackScheduler {
  requestAnimationFrame?(callback: () => void): number;
  cancelAnimationFrame?(handle: number): void;
  now(): number;
}

function browserScheduler(): PlaybackScheduler {
  return {
    requestAnimationFrame:
      typeof requestAnimationFrame === 'function'
        ? (callback) => requestAnimationFrame(() => callback())
        : undefined,
    cancelAnimationFrame:
      typeof cancelAnimationFrame === 'function' ? (handle) => cancelAnimationFrame(handle) : undefined,
    now: () => performance.now(),
  };
}

// If no frame callback arrives for this long during playback, the browser probably does not display
// the video (for example in the 2D view it is hidden, D8), so the ticks come from the rAF fallback.
const FRAME_CALLBACK_SILENCE_MS = 100;

const INITIAL_STATE: PlaybackState = {
  isPlaying: false,
  rate: 1,
  volume: 1,
  duration: 0,
  isBuffering: false,
  error: null,
};

const STATE_SYNC_EVENTS = [
  'play',
  'pause',
  'ratechange',
  'volumechange',
  'durationchange',
  'loadedmetadata',
] as const;

const BUFFERING_ON_EVENTS = ['waiting', 'seeking', 'stalled'] as const;
const BUFFERING_OFF_EVENTS = ['playing', 'seeked', 'canplay'] as const;

// The <video> element is the single source of truth (D1): the commands go directly to the element, and the state
// and the time come back from the events of the element (D2).
export class PlaybackStore implements PlaybackCommands, FrameClock {
  private video: VideoLike | null = null;
  private state: PlaybackState = INITIAL_STATE;
  private lastTickTime = 0;
  private timelineStart = 0;
  private detachListeners: (() => void) | null = null;
  private readonly stateListeners = new Set<() => void>();
  private readonly frameListeners = new Set<(tick: FrameTick) => void>();
  private readonly scheduler: PlaybackScheduler;

  constructor(scheduler: PlaybackScheduler = browserScheduler()) {
    this.scheduler = scheduler;
  }

  getState = (): PlaybackState => this.state;

  subscribeState = (cb: () => void): (() => void) => {
    this.stateListeners.add(cb);
    return () => {
      this.stateListeners.delete(cb);
    };
  };

  subscribeFrame = (cb: (tick: FrameTick) => void): (() => void) => {
    this.frameListeners.add(cb);
    return () => {
      this.frameListeners.delete(cb);
    };
  };

  getMediaTime(): number {
    return this.video?.currentTime ?? 0;
  }

  getLastTickTime = (): number => this.lastTickTime;

  attach(video: VideoLike | null): void {
    this.detachListeners?.();
    this.detachListeners = null;
    this.video = video;
    this.lastTickTime = video?.currentTime ?? 0;
    this.timelineStart = 0;

    if (!video) {
      this.setState(INITIAL_STATE);
      return;
    }

    this.detachListeners = this.listen(video);
    // If the first frame has already loaded (late attachment), loadeddata is already over: we read it out now.
    this.captureTimelineStart(video);
    this.syncFromVideo(video);
  }

  play(): void {
    this.video?.play().catch(() => {});
  }

  pause(): void {
    this.video?.pause();
  }

  seek(t: number): void {
    const video = this.video;
    if (!video) return;
    const max = Number.isFinite(video.duration) && video.duration > 0 ? video.duration : Infinity;
    video.currentTime = Math.min(Math.max(0, t), max);
  }

  skip(dt: number): void {
    if (this.video) this.seek(this.video.currentTime + dt);
  }

  setRate(rate: number): void {
    if (this.video) this.video.playbackRate = rate;
  }

  setVolume(volume: number): void {
    if (this.video) this.video.volume = Math.min(1, Math.max(0, volume));
  }

  reportError(error: Error | null): void {
    this.setState({ ...this.state, error });
  }

  private listen(video: VideoLike): () => void {
    const cleanups: (() => void)[] = [];

    const on = (type: string, handler: () => void) => {
      video.addEventListener(type, handler);
      cleanups.push(() => video.removeEventListener(type, handler));
    };

    const sync = () => this.syncFromVideo(video);
    for (const type of STATE_SYNC_EVENTS) on(type, sync);

    for (const type of BUFFERING_ON_EVENTS) on(type, () => this.setBuffering(true));
    for (const type of BUFFERING_OFF_EVENTS) on(type, () => this.setBuffering(false));

    // After a paused seek or the first frame the frame callback does not necessarily run, so these
    // events also produce a tick.
    on('seeked', () => this.emitFrame(video.currentTime, 'position'));
    on('loadeddata', () => {
      this.captureTimelineStart(video);
      this.emitFrame(video.currentTime, 'position');
    });

    const hasFrameCallback = typeof video.requestVideoFrameCallback === 'function';
    let lastFrameCallbackAt = -Infinity;

    if (hasFrameCallback) {
      let active = true;
      let handle = 0;
      const request = () => {
        handle = video.requestVideoFrameCallback!((_now, metadata) => {
          if (!active) return;
          lastFrameCallbackAt = this.scheduler.now();
          this.emitFrame(metadata.mediaTime, 'frame');
          request();
        });
      };
      request();
      cleanups.push(() => {
        active = false;
        video.cancelVideoFrameCallback?.(handle);
      });
    }

    const scheduler = this.scheduler;
    const requestFrame = scheduler.requestAnimationFrame?.bind(scheduler);
    const cancelFrame = scheduler.cancelAnimationFrame?.bind(scheduler);

    if (requestFrame) {
      let frameHandle: number | null = null;
      const fallbackFrame = () => {
        frameHandle = null;
        if (video.paused) return;
        const silenceMs = FRAME_CALLBACK_SILENCE_MS / Math.max(video.playbackRate, 0.1);
        const silent = !hasFrameCallback || scheduler.now() - lastFrameCallbackAt > silenceMs;
        if (silent && video.currentTime !== this.lastTickTime) this.emitFrame(video.currentTime, 'position');
        frameHandle = requestFrame(fallbackFrame);
      };
      const start = () => {
        if (frameHandle === null && !video.paused) frameHandle = requestFrame(fallbackFrame);
      };
      on('play', start);
      on('playing', start);
      start();
      cleanups.push(() => {
        if (frameHandle !== null) cancelFrame?.(frameHandle);
        frameHandle = null;
      });
    } else if (!hasFrameCallback) {
      on('timeupdate', () => this.emitFrame(video.currentTime, 'position'));
    }

    return () => cleanups.forEach((cleanup) => cleanup());
  }

  private syncFromVideo(video: VideoLike): void {
    this.setState({
      ...this.state,
      isPlaying: !video.paused,
      rate: video.playbackRate,
      volume: video.volume,
      duration: Number.isFinite(video.duration) ? video.duration : 0,
    });
  }

  private setBuffering(isBuffering: boolean): void {
    this.setState({ ...this.state, isBuffering });
  }

  private setState(next: PlaybackState): void {
    const prev = this.state;
    const unchanged =
      prev.isPlaying === next.isPlaying &&
      prev.rate === next.rate &&
      prev.volume === next.volume &&
      prev.duration === next.duration &&
      prev.isBuffering === next.isBuffering &&
      prev.error === next.error;
    if (unchanged) return;

    this.state = next;
    for (const listener of [...this.stateListeners]) listener();
  }

  // The start of the timeline is the time of the first frame on the timeline of the player. If the stream also contains audio,
  // this is not 0: by the measurement it is 0.0213 s with audio (1024/48000 s, one AAC frame), 0 without audio, and frame 0 of
  // the tracking data appears at this time. We read it out when the first frame loads (loadeddata), while standing at the start
  // of the playback (currentTime = 0); elsewhere, for example when starting from a saved position, the start of the first
  // buffered range is not the start of the stream, so the earlier value stays there.
  private captureTimelineStart(video: VideoLike): void {
    if (video.currentTime === 0 && video.buffered.length > 0) {
      this.timelineStart = video.buffered.start(0);
    }
  }

  private emitFrame(mediaTime: number, source: TickSource): void {
    this.lastTickTime = mediaTime;
    const tick: FrameTick = { mediaTime, source, timelineStart: this.timelineStart };
    for (const listener of [...this.frameListeners]) listener(tick);
  }
}
