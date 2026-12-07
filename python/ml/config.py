import os


class Config:
    # Logging
    LOG_LEVEL = os.getenv("LOG_LEVEL", "INFO")

    # RabbitMQ
    RABBITMQ_HOST = os.getenv("RABBITMQ_HOST", "localhost")
    RABBITMQ_PORT = int(os.getenv("RABBITMQ_PORT", "5672"))
    RABBITMQ_USER = os.getenv("RABBITMQ_USER", "admin")
    RABBITMQ_PASS = os.getenv("RABBITMQ_PASS", "password")

    # MinIO: HOST/PORT is where the worker connects, PUBLIC_* goes into the URLs sent
    # to Spring and the browser (https, <domain>, 443 behind a reverse proxy).
    MINIO_HOST = os.getenv("MINIO_HOST", "localhost")
    MINIO_PORT = int(os.getenv("MINIO_PORT", "9000"))
    MINIO_PUBLIC_SCHEME = os.getenv("MINIO_PUBLIC_SCHEME", "http")
    MINIO_PUBLIC_HOST = os.getenv("MINIO_PUBLIC_HOST", MINIO_HOST)
    MINIO_PUBLIC_PORT = int(os.getenv("MINIO_PUBLIC_PORT", MINIO_PORT))
    MINIO_ACCESS_KEY = os.getenv("MINIO_ACCESS_KEY", "SPRING_BOOT_USER")
    MINIO_SECRET_KEY = os.getenv("MINIO_SECRET_KEY", "SuperSecretKey123")
    MINIO_BUCKET = os.getenv("MINIO_BUCKET", "tracking-data")
    RAW_VIDEOS_BUCKET = os.getenv("RAW_VIDEOS_BUCKET", "raw-videos")

    # Model weights, downloaded into the image when it is built.
    #   soccana: outdoor players + referees
    #   yolo11m: indoor players (COCO "person")
    #   ball11n: the ball, any venue
    SOCCANA_MODEL_PATH = os.getenv("SOCCANA_MODEL_PATH", "ml_models/soccana.pt")
    YOLO11M_MODEL_PATH = os.getenv("YOLO11M_MODEL_PATH", "ml_models/yolo11m.pt")
    BALL_MODEL_PATH = os.getenv("BALL_MODEL_PATH", "ml_models/ball11n.pt")

    # The outdoor model uses the size stored in its checkpoint (1280).
    INDOOR_PLAYER_INPUT_SIZE = int(os.getenv("INDOOR_PLAYER_INPUT_SIZE", "1280"))
    # Ball runs at the frame width rounded up to a multiple of 32, capped here.
    BALL_MAX_INPUT_SIZE = int(os.getenv("BALL_MAX_INPUT_SIZE", "2560"))

    # Detector floors; callers apply their own threshold on top.
    PLAYER_LOW_CONFIDENCE = float(os.getenv("PLAYER_LOW_CONFIDENCE", "0.1"))
    BALL_LOW_CONFIDENCE = float(os.getenv("BALL_LOW_CONFIDENCE", "0.02"))
    # ByteTrack's activation threshold: weaker player boxes can only continue a track,
    # and a new track needs 0.1 more.
    PLAYER_CONFIDENCE = float(os.getenv("PLAYER_CONFIDENCE", "0.25"))
    NMS_IOU = float(os.getenv("NMS_IOU", "0.5"))

    # Every frame is analyzed; only every Nth is written to the output JSON.
    EMISSION_INTERVAL = int(os.getenv("EMISSION_INTERVAL", "1"))

    # Size of the HLS video the browser plays; output boxes are scaled to it.
    # Must match s= in python/encoder/main.py.
    HLS_OUTPUT_WIDTH = int(os.getenv("HLS_OUTPUT_WIDTH", "1280"))
    HLS_OUTPUT_HEIGHT = int(os.getenv("HLS_OUTPUT_HEIGHT", "720"))

    # The ball resting at one spot for a while is a free kick, near a corner a corner.
    EVENT_REST_SECONDS = float(os.getenv("EVENT_REST_SECONDS", "2.0"))
    # The minimap position jitters, so "one spot" is a circle of this radius.
    EVENT_REST_RADIUS_METERS = float(os.getenv("EVENT_REST_RADIUS_METERS", "1.5"))
    # The detector misses a resting ball now and then; longer gaps end the rest.
    EVENT_REST_MAX_GAP_SECONDS = float(os.getenv("EVENT_REST_MAX_GAP_SECONDS", "0.5"))
    EVENT_CORNER_DISTANCE_METERS = float(
        os.getenv("EVENT_CORNER_DISTANCE_METERS", "2.5")
    )

    # Longest time a player track can go unseen; shorter gaps are filled.
    PLAYER_TRACK_BUFFER_SECONDS = float(os.getenv("PLAYER_TRACK_BUFFER_SECONDS", "1.2"))

    # Fallback ball confidence weights, for videos too short to train on.
    BALL_CONFIDENCE_WEIGHTS_FOLDER = os.getenv(
        "BALL_CONFIDENCE_WEIGHTS_FOLDER", "ml_models"
    )

    # Ball path: the best single path through the scored candidates of the whole video.
    # A candidate with the neutral probability adds nothing to the score.
    BALL_PATH_NEUTRAL_PROBABILITY = float(
        os.getenv("BALL_PATH_NEUTRAL_PROBABILITY", "0.10")
    )
    # A velocity change of this size costs 0.5.
    BALL_PATH_VELOCITY_SIGMA_MPS = float(
        os.getenv("BALL_PATH_VELOCITY_SIGMA_MPS", "10")
    )
    # Starting the path again without a physical link.
    BALL_PATH_RESTART_COST = float(os.getenv("BALL_PATH_RESTART_COST", "4"))
    BALL_PATH_MAX_SKIP_SECONDS = float(os.getenv("BALL_PATH_MAX_SKIP_SECONDS", "0.24"))
    BALL_PATH_CANDIDATES_PER_FRAME = int(
        os.getenv("BALL_PATH_CANDIDATES_PER_FRAME", "10")
    )
    BALL_MAX_SPEED_MPS = float(os.getenv("BALL_MAX_SPEED_MPS", "35"))
    BALL_REACH_SLACK_METERS = float(os.getenv("BALL_REACH_SLACK_METERS", "1.0"))
    # BALL_PATH_VELOCITY_SIGMA_MPS is for this frame rate and grows with it.
    BALL_VELOCITY_REFERENCE_FPS = float(os.getenv("BALL_VELOCITY_REFERENCE_FPS", "25"))

    # Longest gap between two linked path points that is filled.
    BALL_GAP_FILL_MAX_SECONDS = float(os.getenv("BALL_GAP_FILL_MAX_SECONDS", "0.5"))


config = Config()
