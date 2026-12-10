# Encoder worker

Consumes the `video.process` message (encoder routing key), lens-corrects the
raw video frame by frame, encodes it as HLS (1280 x 720 by default,
`HLS_OUTPUT_WIDTH` / `HLS_OUTPUT_HEIGHT`) and uploads the playlist and segments
to the `hls-streams` bucket. `main.py` is the entry point.

## Lens correction

The message's `lens` block (`{model, coefficients, zoom}`, model `FISHEYE`,
`RADIAL` or `NONE`) is read with `LensCorrection.from_message` from the shared package
(`python/shared/soccer_shared/lens_correction.py`). A missing or null `lens` means the legacy fisheye
(`[0.12, -0.04, 0.08, -0.10]`, zoom `0.75`), so messages from before per-camera
lenses still work. The worker logs the chosen correction at the start of every
job (`Lens correction: ...`).

The ML worker corrects with the same settings, so its boxes line up with this
video; both use the same shared `lens_correction.py`. The HLS output size must match the ML worker's `HLS_OUTPUT_WIDTH` and
`HLS_OUTPUT_HEIGHT`.

The correction is calibrated for 16:9 frames; other aspect ratios log a warning.

## Message fields

Only `fileName` and `lens` matter here; the full message (including `pitch` and
`venue`, which the encoder ignores) is described in `docs/lens-and-tracking.md`.
