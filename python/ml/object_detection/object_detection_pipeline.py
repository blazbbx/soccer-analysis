import json
import logging
import os
import tempfile
import uuid

from config import config
from object_detection.match_settings import MatchSettings
from object_detection.model_registry import ModelRegistry
from object_detection.video_processor import VideoFrameProcessor
from util.minio_client import MinioClient
from util.rabbitmq_client import RabbitMQClient

logger = logging.getLogger(__name__)

INPUT_QUEUE = "video-processing-queue"
OUTPUT_EXCHANGE = "video-exchange"
OUTPUT_ROUTING_KEY = "video.completed"


class ObjectDetectionPipeline:
    def __init__(
        self,
        minio_client: MinioClient,
        rmq_client: RabbitMQClient,
        model_registry: ModelRegistry,
    ):
        self.minio = minio_client
        self.rmq = rmq_client
        self.model_registry = model_registry

    def handle_message(self, ch, method, properties, body):
        if method.redelivered:
            self._refuse_interrupted_attempt(ch, method, body)
            return
        match_id = "UNKNOWN"
        temp_video_path: str | None = None
        try:
            message = json.loads(body)
            match_id = message.get("matchId", "UNKNOWN")
            bucket_name = message.get("bucketName") or config.RAW_VIDEOS_BUCKET
            file_name = message["fileName"]
            settings = MatchSettings.from_message(message)

            logger.info(f"Object detection for matchId={match_id}, file={file_name}")
            logger.info(
                f"Corners={settings.corners}, home={settings.home_color}, "
                f"away={settings.away_color}, ref={settings.referee_color}, "
                f"venue={settings.venue}"
            )
            logger.info(f"Lens correction: {settings.lens_correction.describe()}")
            logger.info(f"Pitch: {settings.pitch}")

            temp_video_path = self._download_video(bucket_name, file_name, match_id)

            processor = VideoFrameProcessor(
                settings=settings, registry=self.model_registry
            )
            tracking = processor.process(temp_video_path)

            json_name = f"{match_id}.json"
            players, balls = len(tracking["trackingData"]), len(tracking["ballData"])
            serialized = json.dumps(tracking)
            del tracking  # can be huge on a full match
            logger.info(
                f"Tracking JSON ready: {len(serialized) / 1_000_000:.2f} MB "
                f"({players} player rows, {balls} ball rows). Uploading..."
            )
            tracking_url = self.minio.upload_json(
                bucket_name=config.MINIO_BUCKET, object_name=json_name, data=serialized
            )

            self.rmq.publish(
                exchange=OUTPUT_EXCHANGE,
                routing_key=OUTPUT_ROUTING_KEY,
                message={"matchId": match_id, "trackingDataUrl": tracking_url},
            )
            logger.info(f"Sent video.completed for matchId={match_id}")

        except Exception as e:
            logger.exception(f"Object detection failed for matchId={match_id}")
            # Spring marks the ML step FAILED on status ERROR.
            self._publish_error(match_id, f"{type(e).__name__}: {e}")
        finally:
            if temp_video_path and os.path.exists(temp_video_path):
                os.remove(temp_video_path)
            ch.basic_ack(delivery_tag=method.delivery_tag)

    def _refuse_interrupted_attempt(self, ch, method, body) -> None:
        """Fails a redelivered match instead of retrying it."""
        try:
            match_id = json.loads(body).get("matchId", "UNKNOWN")
            logger.warning(f"matchId={match_id} was delivered again, not retrying")
            self._publish_error(
                match_id,
                "Processing was interrupted (the ML worker stopped or lost its connection).",
            )
        finally:
            ch.basic_ack(delivery_tag=method.delivery_tag)

    def _publish_error(self, match_id: str, reason: str) -> None:
        self.rmq.publish(
            exchange=OUTPUT_EXCHANGE,
            routing_key=OUTPUT_ROUTING_KEY,
            message={"matchId": match_id, "status": "ERROR", "errorMessage": reason},
        )

    def _download_video(self, bucket: str, key: str, match_id: str) -> str:
        suffix = os.path.splitext(key)[1] or ".mp4"
        out_path = os.path.join(
            tempfile.gettempdir(), f"obj_detect_{match_id}_{uuid.uuid4().hex}{suffix}"
        )
        self.minio.download_file(bucket, key, out_path)
        size = os.path.getsize(out_path)
        if size == 0:
            msg = f"Downloaded video is empty: {bucket}/{key}"
            raise RuntimeError(msg)
        logger.info(f"Downloaded {size / 1_000_000:.1f} MB to {out_path}")
        return out_path


def main():
    logging.basicConfig(
        level=getattr(logging, config.LOG_LEVEL.upper(), logging.INFO),
        format="%(asctime)s [%(levelname)s] %(name)s - %(message)s",
    )
    logger.info("Booting up Object Detection Pipeline...")

    model_registry = ModelRegistry()
    minio_client = MinioClient()
    # No heartbeats: pika can't answer them while a match runs for hours in the
    # callback. consumer_timeout is raised for the same reason (rabbitmq.conf).
    rmq_client = RabbitMQClient(heartbeat_seconds=0)
    rmq_client.connect()

    pipeline = ObjectDetectionPipeline(minio_client, rmq_client, model_registry)
    rmq_client.consume(queue_name=INPUT_QUEUE, callback=pipeline.handle_message)


if __name__ == "__main__":
    main()
