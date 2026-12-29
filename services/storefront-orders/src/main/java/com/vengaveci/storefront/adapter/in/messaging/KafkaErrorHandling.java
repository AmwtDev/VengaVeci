package com.vengaveci.storefront.adapter.in.messaging;

import java.time.Duration;

import org.apache.kafka.common.TopicPartition;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.ExponentialBackOff;

import com.vengaveci.storefront.application.exception.InvalidEventException;

/**
 * Retries a failed event with exponential backoff, then sends it to {topic}.dlq (03 Event Catalog, section 5).
 * A malformed event goes to the dead-letter topic at once, because retrying cannot fix it.
 */
@Configuration
class KafkaErrorHandling {

	@Bean
	DefaultErrorHandler kafkaErrorHandler(
			KafkaTemplate<Object, Object> kafkaTemplate,
			@Value("${storefront.events.retry.initial-interval:500ms}") Duration initialInterval,
			@Value("${storefront.events.retry.max-elapsed:10s}") Duration maxElapsed) {
		DeadLetterPublishingRecoverer recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
				(record, exception) -> new TopicPartition(record.topic() + ".dlq", -1));
		ExponentialBackOff backOff = new ExponentialBackOff(initialInterval.toMillis(), 2.0);
		backOff.setMaxElapsedTime(maxElapsed.toMillis());
		DefaultErrorHandler handler = new DefaultErrorHandler(recoverer, backOff);
		handler.addNotRetryableExceptions(InvalidEventException.class);
		return handler;
	}
}
