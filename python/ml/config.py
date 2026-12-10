import os
from typing import ClassVar


class Config:
    # Logging
    LOG_LEVEL = os.getenv("LOG_LEVEL", "INFO")

    # RabbitMQ
    RABBITMQ_HOST = os.getenv("RABBITMQ_HOST", "localhost")
    RABBITMQ_PORT = int(os.getenv("RABBITMQ_PORT", "5672"))
    RABBITMQ_USER = os.getenv("RABBITMQ_USER", "admin")
    RABBITMQ_PASS = os.getenv("RABBITMQ_PASSWORD", "password")

    # MinIO: HOST/PORT is where the worker connects, PUBLIC_* goes into the URLs sent
    # to Spring and the browser (https, <domain>, 443 behind a reverse proxy).
    MINIO_HOST = os.getenv("MINIO_HOST", "localhost")
    MINIO_PORT = int(os.getenv("MINIO_PORT", "9000"))
    MINIO_PUBLIC_SCHEME = os.getenv("MINIO_PUBLIC_SCHEME", "http")
    MINIO_PUBLIC_HOST = os.getenv("MINIO_PUBLIC_HOST", MINIO_HOST)
    MINIO_PUBLIC_PORT = int(os.getenv("MINIO_PUBLIC_PORT", MINIO_PORT))
    MINIO_ACCESS_KEY = os.getenv("MINIO_ACCESS_KEY", "WORKER_USER")
    MINIO_SECRET_KEY = os.getenv("MINIO_SECRET_KEY", "dev-only-worker-secret")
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
    # A rest this close to the center spot is a kickoff, not a free kick.
    EVENT_KICKOFF_DISTANCE_METERS = float(
        os.getenv("EVENT_KICKOFF_DISTANCE_METERS", "3.0")
    )
    # A goal: the ball is lost this close to a goal line between the posts, stays unseen
    # for a while (it is in the net), and a kickoff follows soon after.
    EVENT_GOAL_DISTANCE_METERS = float(os.getenv("EVENT_GOAL_DISTANCE_METERS", "2.0"))
    EVENT_GOAL_LOST_SECONDS = float(os.getenv("EVENT_GOAL_LOST_SECONDS", "2.0"))
    EVENT_GOAL_KICKOFF_WITHIN_SECONDS = float(
        os.getenv("EVENT_GOAL_KICKOFF_WITHIN_SECONDS", "90")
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

    # Goal detection. The method behind these settings is described in the
    # docstrings of python/ml/goal_detection/.
    #
    # The camera is static, so the goal position never changes after the
    # operator finishes adjusting it. Instead of reading one continuous
    # window, we jump (cheap, keyframe-based ffmpeg seeks -- see
    # field_detection_pipeline.py for the same trick used for a single
    # frame) to several points spread across the match and grab a short,
    # locally-stable burst at each. This both avoids decoding the whole
    # match AND spreads samples across widely-separated moments, so one
    # unlucky static moment (e.g. a kickoff lineup) can't dominate the
    # median by itself.
    GOAL_DETECTION_JUMP_FRACTIONS: ClassVar[list[float]] = [
        float(x)
        for x in os.getenv("GOAL_DETECTION_JUMP_FRACTIONS", "0.25,0.40,0.55,0.70,0.85").split(",")
    ]
    # How long to wait for LOCAL stability at each jump point before giving
    # up on it (e.g. the jump landed mid-zoom) and skipping to the next one.
    GOAL_DETECTION_JUMP_STABILITY_TIMEOUT_SECONDS = float(
        os.getenv("GOAL_DETECTION_JUMP_STABILITY_TIMEOUT_SECONDS", "3"),
    )
    # How much local footage (seconds, once a jump point is confirmed
    # stable) to spread that jump's own samples across -- a little bit of
    # micro-diversity on top of the macro-diversity the separate jumps
    # already give.
    GOAL_DETECTION_BURST_WINDOW_SECONDS = float(os.getenv("GOAL_DETECTION_BURST_WINDOW_SECONDS", "2"))
    # Sparse-optical-flow + RANSAC affine motion magnitude (pixels) below which
    # a frame pair counts as "not moving".
    GOAL_STABILITY_MOTION_THRESHOLD = float(os.getenv("GOAL_STABILITY_MOTION_THRESHOLD", "2.0"))
    # How many consecutive frame pairs must be under the threshold before we
    # call the camera stable (guards against a momentary pause mid-adjustment).
    GOAL_STABILITY_REQUIRED_FRAMES = int(os.getenv("GOAL_STABILITY_REQUIRED_FRAMES", "15"))
    # Total number of frames sampled across all jump points combined, for the
    # temporal median background image.
    GOAL_DETECTION_SAMPLE_COUNT = int(os.getenv("GOAL_DETECTION_SAMPLE_COUNT", "90"))
    # Fine-tuned goal pose model (YOLOv8-Pose, 4 keypoints). If no file exists at this path the worker falls back to
    # the MOCK predictor with a loud warning (see python/ml/goal_detection/goal_pose_predictor.py).
    GOAL_POSE_MODEL_PATH = os.getenv("GOAL_POSE_MODEL_PATH", "ml_models/goal_pose.pt")
    # Inference resolution = the training/evaluation resolution of the goal pose model (exp01 and later: 1280).
    GOAL_POSE_IMGSZ = int(os.getenv("GOAL_POSE_IMGSZ", "1280"))
    # Fixed up front, not tuned on the measurement recordings:
    # detection confidence (the Ultralytics default) and the per-keypoint confidence below which a corner is None.
    GOAL_POSE_BOX_CONF = float(os.getenv("GOAL_POSE_BOX_CONF", "0.25"))
    GOAL_POSE_KPT_CONF = float(os.getenv("GOAL_POSE_KPT_CONF", "0.5"))
    GOAL_POSE_DEVICE = os.getenv("GOAL_POSE_DEVICE", "cpu")

    # Court-corner pose model (YOLOv8-Pose, 4 keypoints). ONE final model trained on every annotated image
    # (court_final01_seed1); it has NO held-out measurement, its error on a new venue is an estimate from the
    # cross-validation of the same recipe (ml_models/court_pose.manifest.json). If the weights are missing the field
    # detection uses the mean court (COURT_MEAN_PRIOR_PATH) alone, with a loud warning; if that file is missing too,
    # the old inset-rectangle mock (see field_detection/corner_predictor.py).
    COURT_POSE_MODEL_PATH = os.getenv("COURT_POSE_MODEL_PATH", "ml_models/court_pose.pt")
    COURT_MEAN_PRIOR_PATH = os.getenv("COURT_MEAN_PRIOR_PATH", "ml_models/court_mean_prior.json")
    # The configuration the model was measured with (the metric m1): the training/evaluation resolution, the LOWEST detection confidence
    # so that the most confident court is always taken, and the per-keypoint confidence below which a corner falls back to the mean
    # court (fixed up front, not tuned: the midpoint of the visibility target 0 / 1, like GOAL_POSE_KPT_CONF).
    COURT_POSE_IMGSZ = int(os.getenv("COURT_POSE_IMGSZ", "1280"))
    COURT_POSE_CONF = float(os.getenv("COURT_POSE_CONF", "0.001"))
    COURT_POSE_KPT_CONF = float(os.getenv("COURT_POSE_KPT_CONF", "0.5"))
    COURT_POSE_DEVICE = os.getenv("COURT_POSE_DEVICE", "cpu")

    # Jersey-color suggestion in the field-detection worker. Frames are sampled evenly between the two
    # fractions of the video duration (same cheap ffmpeg seek trick as the goal detection);
    # 0 frames disables the suggestion (the corners are still returned).
    COLOR_SUGGESTION_FRAME_COUNT = int(os.getenv("COLOR_SUGGESTION_FRAME_COUNT", "12"))
    COLOR_SUGGESTION_START_FRACTION = float(os.getenv("COLOR_SUGGESTION_START_FRACTION", "0.15"))
    COLOR_SUGGESTION_END_FRACTION = float(os.getenv("COLOR_SUGGESTION_END_FRACTION", "0.85"))
    # Fewer person-detection color samples than this => no suggestion (clustering three
    # groups from a handful of points is meaningless).
    COLOR_SUGGESTION_MIN_SAMPLES = int(os.getenv("COLOR_SUGGESTION_MIN_SAMPLES", "12"))


config = Config()
