import type { VideoLike } from '../playbackStore';

export class FakeVideo extends EventTarget implements VideoLike {
  duration = 100;
  paused = true;
  // The start of the first buffered range: the start of the timeline (1024/48000 s with audio, 0 without audio).
  bufferedStart = 0;
  // Whether there is buffered data yet: it becomes true with the loadeddata event (in the browser the first frame is there then too).
  loaded = false;
  private time = 0;
  private rate = 1;
  private vol = 1;

  get buffered(): { readonly length: number; start(index: number): number } {
    return { length: this.loaded ? 1 : 0, start: () => this.bufferedStart };
  }

  override dispatchEvent(event: Event): boolean {
    if (event.type === 'loadeddata') this.loaded = true;
    return super.dispatchEvent(event);
  }

  get currentTime(): number {
    return this.time;
  }

  set currentTime(value: number) {
    this.time = value;
    this.dispatchEvent(new Event('seeking'));
    this.dispatchEvent(new Event('seeked'));
  }

  // Time progress during playback: it does not trigger a seek event.
  advanceTime(value: number): void {
    this.time = value;
  }

  get playbackRate(): number {
    return this.rate;
  }

  set playbackRate(value: number) {
    this.rate = value;
    this.dispatchEvent(new Event('ratechange'));
  }

  get volume(): number {
    return this.vol;
  }

  set volume(value: number) {
    this.vol = value;
    this.dispatchEvent(new Event('volumechange'));
  }

  play(): Promise<void> {
    this.paused = false;
    this.dispatchEvent(new Event('play'));
    this.dispatchEvent(new Event('playing'));
    return Promise.resolve();
  }

  pause(): void {
    this.paused = true;
    this.dispatchEvent(new Event('pause'));
  }
}

// A browser that supports requestVideoFrameCallback.
export class FakeFrameVideo extends FakeVideo {
  private pending = new Map<number, (now: number, metadata: { mediaTime: number }) => void>();
  private nextHandle = 1;

  requestVideoFrameCallback(callback: (now: number, metadata: { mediaTime: number }) => void): number {
    const handle = this.nextHandle++;
    this.pending.set(handle, callback);
    return handle;
  }

  cancelVideoFrameCallback(handle: number): void {
    this.pending.delete(handle);
  }

  get pendingFrameCallbacks(): number {
    return this.pending.size;
  }

  presentFrame(mediaTime: number): void {
    const callbacks = [...this.pending.values()];
    this.pending.clear();
    for (const callback of callbacks) callback(0, { mediaTime });
  }
}
