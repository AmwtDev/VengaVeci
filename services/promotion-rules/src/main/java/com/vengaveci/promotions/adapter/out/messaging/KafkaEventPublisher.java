package com.vengaveci.promotions.adapter.out.messaging;

import java.time.Duration;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.stereotype.Component;

import com.vengaveci.promotions.application.port.out.EventPublisher;

@Component
class KafkaEventPublisher implements EventPublisher {

	private final KafkaTemplate<String, String> kafka;
	private final Duration timeout;

	KafkaEventPublisher(KafkaTemplate<String, String> kafka,
			@Value("${promotions.outbox.relay.send-timeout:10s}") Duration timeout) {
		this.kafka = kafka;
		this.timeout = timeout;
	}

	@Override
	public void publish(String topic, String key, String value) {
		try {
			kafka.send(topic, key, value).get(timeout.toMillis(), TimeUnit.MILLISECONDS);
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException("Interrupted while publishing to " + topic + ".", exception);
		} catch (ExecutionException | TimeoutException exception) {
			throw new IllegalStateException("Kafka did not acknowledge the event on " + topic + ".", exception);
		}
	}
}
