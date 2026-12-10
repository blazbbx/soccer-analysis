// The boxes of the tracking data are in this space: the backend scales them to this from the raw resolution
// (HLS_OUTPUT_WIDTH/HEIGHT in the config.py of the ML worker and in encoder/main.py; the three values must match).
export const VIDEO_VIEW = { width: 1280, height: 720 } as const;
