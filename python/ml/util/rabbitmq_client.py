import functools
import json
import logging
import threading
import time
from typing import Callable

import pika

from config import config

logger = logging.getLogger(__name__)


class RabbitMQClient:
    def __init__(self):
        self.credentials = pika.PlainCredentials(
            config.RABBITMQ_USER, config.RABBITMQ_PASS
        )
        self.parameters = pika.ConnectionParameters(
            host=config.RABBITMQ_HOST,
            port=config.RABBITMQ_PORT,
            virtual_host="/",
            credentials=self.credentials,
            heartbeat=60,  # Send heartbeat every 60 seconds to keep connection alive
        )
        self.connection = None
        self.channel = None

    def connect(self):
        while True:
            try:
                logger.info(
                    f"[*] Attempting to connect to RabbitMQ at {config.RABBITMQ_HOST}..."
                )
                self.connection = pika.BlockingConnection(self.parameters)
                self.channel = self.connection.channel()
                logger.info("[*] Successfully connected to RabbitMQ!")
                break
            except pika.exceptions.AMQPConnectionError:
                logger.warning(
                    f"[!] RabbitMQ not ready at {config.RABBITMQ_HOST}. Retrying in 5 seconds..."
                )
                time.sleep(5)

    def publish(self, exchange: str, routing_key: str, message: dict):
        max_retries = 3
        for attempt in range(max_retries):
            try:
                if not self.channel or self.channel.is_closed:
                    logger.warning("[!] Channel is closed or not initialized. Reconnecting...")
                    self.connect()

                self.channel.basic_publish(
                    exchange=exchange,
                    routing_key=routing_key,
                    body=json.dumps(message),
                    properties=pika.BasicProperties(content_type="application/json"),
                )
                return  # Success
            except (pika.exceptions.ChannelWrongStateError, 
                    pika.exceptions.ConnectionWrongStateError,
                    pika.exceptions.StreamLostError,
                    pika.exceptions.AMQPConnectionError) as e:
                logger.warning(f"[!] RabbitMQ publish error (attempt {attempt+1}/{max_retries}): {e}")
                if attempt < max_retries - 1:
                    time.sleep(5)
                    self.connect()
                else:
                    logger.error(f"[!] Failed to publish after {max_retries} attempts")
                    raise

    def consume(self, queue_name: str, callback: Callable):
        if not self.channel:
            raise Exception("Channel not initialized. Call connect() first.")

        self.channel.queue_declare(queue=queue_name, durable=True)
        self.channel.basic_consume(queue=queue_name, on_message_callback=callback)
        logger.info(f"[*] Waiting for messages in queue: '{queue_name}'")

        while True:
            try:
                self.channel.start_consuming()
            except (pika.exceptions.ConnectionWrongStateError,
                    pika.exceptions.ChannelWrongStateError,
                    pika.exceptions.AMQPConnectionError) as e:
                logger.warning(f"[!] Connection error during consume: {e}. Reconnecting...")
                time.sleep(5)
                self.connect()
                self.channel.queue_declare(queue=queue_name, durable=True)
                self.channel.basic_consume(queue=queue_name, on_message_callback=callback)
            except KeyboardInterrupt:
                logger.info("[*] Consumer interrupted by user")
                break

    def consume_long_running(self, queue_name: str, callback: Callable[[bytes], None]):
        """Run each message's callback on a worker thread so the IO loop keeps sending heartbeats."""
        if not self.channel:
            raise Exception("Channel not initialized. Call connect() first.")

        self.channel.queue_declare(queue=queue_name, durable=True)
        self.channel.basic_qos(prefetch_count=1)
        self.channel.basic_consume(
            queue=queue_name,
            on_message_callback=lambda ch, method, _props, body: self._start_worker(
                callback, ch, method, body,
            ),
        )
        logger.info(f"[*] Waiting for long-running messages in queue: '{queue_name}'")
        self.channel.start_consuming()

    def publish_from_worker(self, exchange: str, routing_key: str, message: dict):
        done = threading.Event()
        errors: list[Exception] = []

        def publish_on_io_thread():
            try:
                self.publish(exchange, routing_key, message)
            except Exception as e:
                errors.append(e)
            finally:
                done.set()

        self.connection.add_callback_threadsafe(publish_on_io_thread)
        done.wait()
        if errors:
            raise errors[0]

    def _start_worker(self, callback: Callable[[bytes], None], ch, method, body: bytes):
        threading.Thread(
            target=self._run_and_ack,
            args=(callback, ch, method, body),
            daemon=True,
        ).start()

    def _run_and_ack(self, callback: Callable[[bytes], None], ch, method, body: bytes):
        try:
            callback(body)
        finally:
            self.connection.add_callback_threadsafe(
                functools.partial(ch.basic_ack, delivery_tag=method.delivery_tag),
            )
