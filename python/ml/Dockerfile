# syntax=docker/dockerfile:1.7
FROM python:3.13-slim

# OS-level deps. apt's cache is mounted so the .deb files survive image rebuilds.
# ffmpeg: required at runtime by ffmpeg-python (it shells out to the binary).
# libgl1 / libglib2.0-0: required by opencv (pulled in via supervision).
# curl / ca-certificates: download the model weights at build time.
RUN --mount=type=cache,target=/var/cache/apt,sharing=locked \
    --mount=type=cache,target=/var/lib/apt,sharing=locked \
    rm -f /etc/apt/apt.conf.d/docker-clean && \
    apt-get update && \
    apt-get install -y --no-install-recommends \
        ffmpeg \
        libgl1 \
        libglib2.0-0 \
        curl \
        ca-certificates

COPY --from=ghcr.io/astral-sh/uv:latest /uv /usr/local/bin/uv

WORKDIR /app

# Modules at /app (config.py, util/, field_detection/, object_detection/) are imported
# as top-level packages by the worker scripts (e.g. `from config import config`). Running
# `python field_detection/foo.py` only puts /app/field_detection/ on sys.path, so we add
# /app explicitly here.
#
# UV_LINK_MODE=copy avoids the hardlink fallback warning when uv's cache is on a
# different filesystem than /app (always true when we mount the cache from BuildKit).
#
# UV_PYTHON pins the image's own interpreter (as Dockerfile.gpu does): .python-version names the version of the GPU
# image, and without the pin `uv run` would rebuild the whole environment with it at every container start.
# UV_NO_DEV keeps the dev tools (ruff) out of the image, also when uv run syncs at start.
ENV PYTHONPATH=/app \
    UV_LINK_MODE=copy \
    UV_PYTHON=/usr/local/bin/python3 \
    UV_NO_DEV=1

# YOLO_OFFLINE: ultralytics must never reach the network at runtime (it would
# otherwise check for updates and fetch missing assets); every weight file is
# baked in below and checked at boot by ModelRegistry.
ENV YOLO_OFFLINE=true

# Install Python deps first so the layer is cached unless lockfiles change.
# The BuildKit cache mount persists uv's download cache across rebuilds — so even
# when uv.lock changes (adding a dep, bumping a version), only the diff is fetched
# from PyPI instead of redownloading every wheel from scratch.
# Shared code (python/shared), passed in by compose as the extra build context "shared";
# /shared is the ../shared path dependency in pyproject.toml.
COPY --from=shared . /shared
COPY pyproject.toml uv.lock ./
RUN --mount=type=cache,target=/root/.cache/uv \
    uv sync --frozen --no-install-project

# Model weights, pinned by upstream revision and by SHA-256 so a build can never
# silently pick up different weights. They live in ml_models/ and the worker
# never downloads anything at runtime. Before COPY . . so code changes do not
# re-download them. (Local *.pt files are excluded by .dockerignore.)
#   soccana: https://huggingface.co/Adit-jain/soccana         (outdoor players + referees)
#   ball11n: https://huggingface.co/boxerab/gst-python-ml-football  (ball)
#   yolo11m: Ultralytics release v8.3.0                        (indoor players)
RUN mkdir -p ml_models && \
    curl --fail --location --silent --show-error \
        --output ml_models/soccana.pt \
        https://huggingface.co/Adit-jain/soccana/resolve/305936007fe7d19ea528d73d08ccd7e70d088adf/Model/weights/best.pt && \
    curl --fail --location --silent --show-error \
        --output ml_models/ball11n.pt \
        https://huggingface.co/boxerab/gst-python-ml-football/resolve/6ff6c36efe5d319d53dde44b2a93377caba74172/ball11n.pt && \
    curl --fail --location --silent --show-error \
        --output ml_models/yolo11m.pt \
        https://github.com/ultralytics/assets/releases/download/v8.3.0/yolo11m.pt && \
    printf '%s\n' \
        "dd5f0bec29931dfe22f6dc691dde75d5cf3d3b48ec4cfe5ac2d115538cfd1123  ml_models/soccana.pt" \
        "f0c1041f43806454083ad851fe2fbb3db48bc3d51a42430be219a22bedbb1714  ml_models/ball11n.pt" \
        "d5ffc1a674953a08e11a8d21e022781b1b23a19b730afc309290bd9fb5305b95  ml_models/yolo11m.pt" \
        | sha256sum -c -

COPY . .

# Compose overrides this per service so the same image can run different pipelines.
CMD ["uv", "run", "python", "field_detection/field_detection_pipeline.py"]
