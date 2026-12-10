# soccer-analysis
Football match analysis with computer vision - independent laboratory project and thesis topic

A match-analysis platform for amateur football and futsal coaches. A coach uploads a recording from a
single fixed camera; the system corrects the lens distortion, detects and tracks the players and the
ball, maps them onto a top-down minimap, detects key events (goals, corners, free kicks), and plays
the video back in the browser with the tracking drawn over it.

## Services

| Service | What it does | Local address |
|---|---|---|
| `frontend` | React web application | http://localhost:5173 |
| `football-analysis` | Spring Boot backend (REST API, SSE) | http://localhost:8081 |
| `keycloak` | Login and user management | http://localhost:9080 |
| `minio` | Object storage for videos, streams and tracking data | API http://localhost:9000, console http://localhost:9001 |
| `rabbitmq` | Message broker between the backend and the workers | management UI http://localhost:15672 |
| `postgres` | Database of the backend and Keycloak | `localhost:5433` |
| `field-detection-worker` | Finds the pitch corners and suggests the team colors | – |
| `goal-detection-worker` | Finds the goal posts | – |
| `encoder-worker` | Corrects the lens distortion and encodes the video to HLS | – |
| `object-detection-worker` | Player and ball detection, tracking, minimap, events | – |
| `clip-render-worker` | Renders the clips coaches share | – |

`postgres-setup` and `minio-setup` are one-shot containers that create the databases, buckets and
service accounts, then exit.

## Prerequisites

- Docker Desktop (or Docker Engine with the Compose plugin). Give the Docker VM at least 8 GB of
  memory: the ML workers load large models and 4K frames.
- Optional: an NVIDIA GPU with a recent driver (on Windows through WSL2) for faster object detection.

## Running locally

Start the whole stack from the repository root. The first build takes a while, mostly because of the
ML worker images.

```bash
docker compose up -d --build
```

Then open http://localhost:5173 and log in with one of the users below.

After changing the code of one service, rebuild and restart only that one:

```bash
docker compose build football-analysis
docker compose up -d football-analysis
```

To run the object detection on the GPU, add the GPU overlay:

```bash
docker compose -f docker-compose.yml -f docker-compose-gpu.yml up -d object-detection-worker
```

Stop the stack with `docker compose down`. `docker compose down -v` also deletes the volumes, which
means every match, video, team and Keycloak user created since the start: the next start begins with
an empty database and the default users only.

Useful while working:

```bash
docker compose ps                                  # what runs
docker compose logs -f object-detection-worker     # follow one service's log
```

## Default users

These users exist only in the local stack (the realm file in `keycloak-config-dev` is not used by the
deploy compose file). The password of every one of them is `test`.

| Role | Login |
|---|---|
| Platform admin | `admin@test.test` |
| Coach | `coach@test.test` |
| Player | `player@test.test` |
| Fan | `fan@test.test` |
| Parent | `parent@test.test` |
| Club admin | `clubadmin@test.test` |
| Coach and parent | `coachparent@test.test` |
| Club admin and coach | `clubadmincoach@test.test` |

Admin consoles:

| Console | Address | User | Password |
|---|---|---|---|
| Keycloak | http://localhost:9080 | `admin` | `admin` |
| MinIO | http://localhost:9001 | `admin` | `password123` |
| RabbitMQ | http://localhost:15672 | `admin` | `password` |

On a fresh database a coach has no team, and a coach cannot create one: only the platform admin, or a
club admin inside their club, can. Log in as `admin@test.test`, create a team on the admin page, and
add the coach to it under the team's members.

## Typical flow

1. As `admin@test.test`: create a team and add `coach@test.test` to it as coach.
2. As `coach@test.test`: upload a match video. Choose the pitch type, the venue, and whether the
   camera has a fisheye lens (and which camera).
3. Confirm or correct the pitch corners, the goals and the team colors the system suggests.
4. Wait for the processing to finish, then open the match to watch it with the tracking overlay and
   the minimap.

## Troubleshooting

- **The backend does not start and the log shows a Flyway migration error.** The database volume is
  older than the migrations. Reset it with `docker compose down -v` (this deletes all local data).
- **Uploading a video fails with 403 `SignatureDoesNotMatch`, or the upload hangs at preprocessing.**
  The MinIO container or its service accounts are older than the current compose file. Recreate
  MinIO and run its setup again (the stored videos are kept):

  ```bash
  docker compose up -d minio
  docker compose up minio-setup
  ```

  An "overlapping prefixes" error about the bucket notification in the setup output is harmless: the
  notification already exists.
- **The MinIO images cannot be pulled.** MinIO no longer publishes free images; the compose files use
  Chainguard's builds (`cgr.dev/chainguard/minio`, `cgr.dev/chainguard/minio-client`) instead.
