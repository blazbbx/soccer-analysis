# soccer-shared

Code used by more than one Python service, installed into each of them as a
local package (`import soccer_shared`).

| module | what | used by |
|---|---|---|
| `soccer_shared/lens_correction.py` | converts frames and points between the raw camera image and the lens-corrected image (`FISHEYE`, `RADIAL`, `NONE`) | encoder, field detection, object detection |

## How the services get it

- **Locally:** `python/encoder/pyproject.toml` and `python/ml/pyproject.toml` list
  `soccer-shared` as a path dependency (`../shared`, editable), so `uv run` /
  `uv sync` in a service folder installs it and picks up changes immediately.
- **In Docker:** each service keeps its own build context; the compose files pass
  this folder as an extra build context named `shared`, and the Dockerfiles copy
  it to `/shared` (which is `../shared` from the service's `/app`) before
  `uv sync`. Without compose, build with
  `docker build --build-context shared=python/shared python/encoder`.

After changing a dependency here, run `uv lock` in both service folders.
