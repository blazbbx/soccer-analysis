# lens_catalog

Offline tool that builds the lens catalog the backend imports:
`backend/football-analysis/src/main/resources/lens-catalog/lens-catalog.json`.

It converts the [lensfun](https://github.com/lensfun/lensfun) lens database into
production's lens correction coefficients (`FISHEYE` / `RADIAL`, see
`python/shared/soccer_shared/lens_correction.py`) and adds the hand-calibrated lenses from
`hand_calibrated_lenses.json`.

```bash
cd python/tools/lens_catalog
uv run export_lens_catalog.py
```

This asks GitHub for the latest lensfun release, downloads its tarball into a
temporary folder, reads `data/db/*.xml` (no native lensfun library needed),
fits every lens and overwrites the catalog file. It prints what was converted
and what was skipped (and why). Commit the regenerated JSON.

Offline, with an already extracted lensfun database:

```bash
uv run export_lens_catalog.py --xml-folder path/to/lensfun/data/db --lensfun-version v0.3.4
```

## Files

| file | what |
|---|---|
| `lensfun_database.py` | reads the lensfun XML into `LensfunLens` objects (one calibration per lens) |
| `distortion_model_fitter.py` | fits our `FISHEYE` / `RADIAL` coefficients and `zoom` to a lensfun calibration |
| `export_lens_catalog.py` | CLI: download, fit, merge hand-calibrated entries, write the JSON |
| `hand_calibrated_lenses.json` | lenses we calibrated ourselves |

## Catalog format

```json
{
  "source": "lensfun",
  "lensfunVersion": "v0.3.4",
  "generatedAt": "2026-11-13T11:17:34Z",
  "entries": [
    {
      "id": "gopro-hero4",
      "maker": "GoPro",
      "model": "HERO4",
      "cameraNames": ["GoPro HERO4 Silver"],
      "lensModel": "FISHEYE",
      "coefficients": [0.00291278, 0.01273067, -0.02262619, 0.00915605],
      "zoom": 0.894,
      "source": "lensfun"
    }
  ]
}
```

- `id` is a stable slug of maker and model. Lenses lensfun lists more than once
  (other mount or calibration sensor) get the mount and then the crop factor
  appended. Ids never depend on which lenses happened to fit.
- `cameraNames` is filled for fixed-lens cameras only (compacts, action cams,
  drones: lensfun mounts starting with a lower-case letter). An interchangeable
  lens fits bodies with different sensor sizes, and the coefficients depend on
  the sensor, so no bodies are listed for it; search those by lens name.
- `coefficients`: `FISHEYE` → `[k1, k2, k3, k4]` (cv2.fisheye);
  `RADIAL` → `[k1, k2, p1, p2, k3]` (cv2 standard model, `p1 = p2 = 0`).

## How a lensfun calibration is converted

The full formulas are in the docstrings of `LensfunRadialMapping` and
`DistortionModelFitter`; in short:

- Our convention: camera matrix `fx = fy = width / 2`, principal point in the
  image centre, output focal length scaled by `zoom`.
- lensfun's distortion maps an undistorted radius to the raw radius, with radius
  1 = half of the calibration frame's **shorter** side
  (poly3 `r_d = r_u (1 - k1 + k1 r_u^2)`, poly5 `r_d = r_u (1 + k1 r_u^2 + k2 r_u^4)`,
  ptlens `r_d = r_u (a r_u^3 + b r_u^2 + c r_u + 1 - a - b - c)`).
  Fisheye lenses are first projected with their own projection
  (equidistant, stereographic, equisolid) using the focal length in those units.
- Assumption: the 16:9 video is the largest 16:9 crop of the calibration frame
  (full width for 4:3 / 3:2 sensors). lensfun's own 16:9 camera variants (e.g.
  Canon PowerShot G5 X 16:9) agree with this to 0.03 %.
- Zoom lenses: only the shortest focal length (widest angle) is converted.
- lensfun types fisheye / stereographic / equisolid → `FISHEYE`,
  rectilinear → `RADIAL`; panoramic, equirectangular, orthographic and Thoby
  fisheyes are skipped.
- 200 raw radii from the centre to the frame corner (at most 80° off-axis) are
  fitted with `scipy.optimize.least_squares`. The fit error is the worst point,
  in pixels on a 1920-wide frame; the limit is 1.5 px.
- Fallback for rectilinear lenses: when the `RADIAL` fit is above 1.5 px, the
  `FISHEYE` model is fitted too and used (`lensModel: "FISHEYE"`) if it is
  within 1.5 px. OpenCV's radial polynomial has only odd powers and cannot
  follow lensfun's ptlens curves on strongly distorted wide lenses (many action
  cams and drones); both models produce the same rectilinear image. A lens is
  skipped only when both fits are above 1.5 px.
- A fit is used only if production can invert it: the curve must keep rising
  over the frame, and OpenCV's own iteration (`cv2.undistortPointsIter` for
  `RADIAL`, `cv2.fisheye.undistortPoints` with its default 10 Newton steps for
  `FISHEYE`, emulated in numpy) must recover every raw radius within 0.1 px.
  Otherwise the next model is tried, or the lens is skipped as
  "not invertible by OpenCV".
- `zoom` is the widest view whose corrected frame has no black border, never
  above 1. Pincushion lenses therefore keep a thin black border at zoom 1.

## Adding a hand-calibrated lens (e.g. the Hikvision DS-2DE2A404IW-DE3/W)

1. Calibrate the camera on 16:9 footage in the production convention
   (`fx = fy = width / 2`, principal point in the centre) and find the zoom that
   removes the black border.
2. Add an entry to `hand_calibrated_lenses.json`:

   ```json
   {
     "id": "hikvision-ds-2de2a404iw-de3-w",
     "maker": "Hikvision",
     "model": "DS-2DE2A404IW-DE3/W",
     "cameraNames": ["Hikvision DS-2DE2A404IW-DE3/W"],
     "lensModel": "RADIAL",
     "coefficients": [k1, k2, p1, p2, k3],
     "zoom": 0.9,
     "source": "hand-calibrated",
     "calibrationNotes": "how, at which resolution and in which mode it was measured"
   }
   ```

   `lensModel` is `FISHEYE` (4 coefficients), `RADIAL` (5 coefficients) or
   `NONE` (empty list, a camera without visible distortion);
   `id` must be a lower-case slug; `calibrationNotes` is documentation only and
   is not exported. A hand-calibrated entry replaces a lensfun entry with the
   same `id`.
3. Re-run the export (`uv run export_lens_catalog.py`) and commit both
   `hand_calibrated_lenses.json` and the regenerated `lens-catalog.json`.

## How Spring imports the catalog

The backend bundles `lens-catalog.json` (the file this tool writes) and
`LensCatalogImporter` reads it on every start. It hashes the file (SHA-256) and
compares the hash with `lens_catalog_versions.content_hash`; if equal, nothing
happens, otherwise every entry is upserted by `slug` (the `id` above) and the new
hash is stored. After re-exporting: commit the JSON, rebuild the backend image,
restart. Entries removed from the JSON are not deleted from the table, and
cameras users already created are copies and do not change.

`LensCatalogUpdateChecker` also runs weekly (Monday 04:00, setting
`lens-catalog.update-check-cron`) and checks GitHub for a newer lensfun release.
It only reports; running this tool stays a manual step.

The database side is described in `docs/lens-and-tracking.md` (repository root).
