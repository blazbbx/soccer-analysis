// What a view hands over to the recording. The video view has no scene canvas (the backend attaches the video to it).
export interface RecordingSurfaceHandle {
  readonly sceneCanvas?: HTMLCanvasElement | null;
  readonly contentCanvas: HTMLCanvasElement | null;
}
