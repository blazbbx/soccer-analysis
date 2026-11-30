import os
from typing import ClassVar


class Config:
    # Logging
    LOG_LEVEL = os.getenv("LOG_LEVEL", "INFO")

    # RabbitMQ
    RABBITMQ_HOST = os.getenv("RABBITMQ_HOST", "localhost")
    RABBITMQ_PORT = int(os.getenv("RABBITMQ_PORT", 5672))
    RABBITMQ_USER = os.getenv("RABBITMQ_USER", "admin")
    RABBITMQ_PASS = os.getenv("RABBITMQ_PASSWORD", "password")

    # MinIO — `MINIO_HOST/PORT` is what the worker connects to (inside Docker:
    # the service name `minio`). `MINIO_PUBLIC_SCHEME/HOST/PORT` is what the
    # worker bakes into URLs it hands back to Spring / the browser — those
    # need to be reachable from outside Docker. For HTTPS through a reverse
    # proxy on a public domain, set scheme=https, host=<domain>, port=443.
    MINIO_HOST = os.getenv("MINIO_HOST", "localhost")
    MINIO_PORT = int(os.getenv("MINIO_PORT", 9000))
    MINIO_PUBLIC_SCHEME = os.getenv("MINIO_PUBLIC_SCHEME", "http")
    MINIO_PUBLIC_HOST = os.getenv("MINIO_PUBLIC_HOST", MINIO_HOST)
    MINIO_PUBLIC_PORT = int(os.getenv("MINIO_PUBLIC_PORT", MINIO_PORT))
    MINIO_ACCESS_KEY = os.getenv("MINIO_ACCESS_KEY", "WORKER_USER")
    MINIO_SECRET_KEY = os.getenv("MINIO_SECRET_KEY", "dev-only-worker-secret")
    MINIO_BUCKET = os.getenv("MINIO_BUCKET", "tracking-data")
    RAW_VIDEOS_BUCKET = os.getenv("RAW_VIDEOS_BUCKET", "raw-videos")

    # Defisheying — same coefficients the field-detection pipeline uses.
    DEFISH_COEFFS: ClassVar[list[float]] = [
        float(x)
        for x in os.getenv("DEFISH_COEFFS", "0.1200,-0.0400,0.0800,-0.1000").split(",")
    ]
    DEFISH_ZOOM = float(os.getenv("DEFISH_ZOOM", "0.75"))

    # YOLO model
    YOLO_MODEL_PATH = os.getenv("YOLO_MODEL_PATH", "ml_models/best.pt")
    PLAYER_CLASS_NAME = os.getenv("PLAYER_CLASS_NAME", "person")
    BALL_CLASS_NAME = os.getenv("BALL_CLASS_NAME", "sports ball")
    # Players run at standard confidence; ball recall is poor on the current weights,
    # so we accept much lower-confidence ball detections and let the event state
    # machine filter out spurious hits.
    PLAYER_CONF = float(os.getenv("PLAYER_CONF", "0.25"))
    BALL_CONF = float(os.getenv("BALL_CONF", "0.05"))
    NMS_IOU = float(os.getenv("NMS_IOU", "0.5"))

    # Inference runs on every frame so we never miss a ball detection. The emission
    # interval controls how many of those frames are written to the output JSON:
    # 1 = every frame, N = every Nth.
    EMISSION_INTERVAL = int(os.getenv("EMISSION_INTERVAL", "1"))

    # Resolution of the HLS video the frontend actually plays. Bboxes emitted by
    # the worker are scaled down from the native defished frame size into this
    # space so they line up with `video.videoWidth` / `video.videoHeight` in the
    # browser. These MUST match the `s=` argument in python/encoder/main.py.
    HLS_OUTPUT_WIDTH = int(os.getenv("HLS_OUTPUT_WIDTH", "1280"))
    HLS_OUTPUT_HEIGHT = int(os.getenv("HLS_OUTPUT_HEIGHT", "720"))

    # Minimap pixel dimensions. Must match the minimap image rendered by the frontend.
    MINIMAP_WIDTH = int(os.getenv("MINIMAP_WIDTH", "105"))
    MINIMAP_HEIGHT = int(os.getenv("MINIMAP_HEIGHT", "68"))

    # Event detection — positional constants as fractions of the minimap so the
    # rules are camera- and pitch-size-independent.
    GOAL_X_FRACTION_MIN = float(os.getenv("GOAL_X_FRACTION_MIN", "0.4625"))
    GOAL_X_FRACTION_MAX = float(os.getenv("GOAL_X_FRACTION_MAX", "0.5375"))
    GOAL_OUTSIDE_BAND_FRACTION = float(os.getenv("GOAL_OUTSIDE_BAND_FRACTION", "0.05"))
    CORNER_RADIUS_FRACTION = float(os.getenv("CORNER_RADIUS_FRACTION", "0.06"))
    BALL_STATIONARY_VEL_FRACTION = float(
        os.getenv("BALL_STATIONARY_VEL_FRACTION", "0.02"),
    )

    EVENT_WINDOW_FRAMES = int(os.getenv("EVENT_WINDOW_FRAMES", "90"))
    EVENT_MIN_HITS = int(os.getenv("EVENT_MIN_HITS", "3"))
    GOAL_REFRACTORY_FRAMES = int(os.getenv("GOAL_REFRACTORY_FRAMES", "900"))
    CORNER_REFRACTORY_FRAMES = int(os.getenv("CORNER_REFRACTORY_FRAMES", "150"))
    FREEKICK_REFRACTORY_FRAMES = int(os.getenv("FREEKICK_REFRACTORY_FRAMES", "150"))
    FREEKICK_STATIONARY_FRAMES = int(os.getenv("FREEKICK_STATIONARY_FRAMES", "60"))

    # ByteTrack
    PLAYER_TRACK_BUFFER = int(os.getenv("PLAYER_TRACK_BUFFER", "30"))
    BALL_TRACK_BUFFER = int(os.getenv("BALL_TRACK_BUFFER", "120"))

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
