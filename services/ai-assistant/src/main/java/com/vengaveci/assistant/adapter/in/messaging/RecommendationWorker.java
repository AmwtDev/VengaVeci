package com.vengaveci.assistant.adapter.in.messaging;

import java.time.Duration;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.assistant.adapter.out.messaging.RiskSignalCodec;
import com.vengaveci.assistant.application.exception.InvalidEventException;
import com.vengaveci.assistant.application.usecase.GenerateRecommendationUseCase;
import com.vengaveci.assistant.domain.RiskSignal;

/**
 * The background worker of {@code recommendation.generate} (S6-05). A failure is retried a few times with a
 * growing pause; after the last try, or at once for a body that cannot be read, the job is rejected without
 * requeue and RabbitMQ moves it to {@code recommendation.generate.dlq}.
 */
@Component
class RecommendationWorker {

	private static final Logger LOG = LoggerFactory.getLogger(RecommendationWorker.class);

	private final GenerateRecommendationUseCase generate;
	private final RiskSignalCodec codec;
	private final int attempts;
	private final Duration backoff;

	RecommendationWorker(GenerateRecommendationUseCase generate, ObjectMapper objectMapper,
			@Value("${assistant.worker.attempts:3}") int attempts,
			@Value("${assistant.worker.backoff:500ms}") Duration backoff) {
		this.generate = generate;
		this.codec = new RiskSignalCodec(objectMapper);
		this.attempts = attempts;
		this.backoff = backoff;
	}

	@RabbitListener(id = "recommendation-worker", queues = "${assistant.queues.generate}",
			autoStartup = "${assistant.worker.enabled:true}")
	void onJob(Message message) {
		RiskSignal signal;
		try {
			signal = codec.decode(message.getBody());
		} catch (InvalidEventException exception) {
			throw new AmqpRejectAndDontRequeueException("Unreadable job.", exception);
		}
		RuntimeException last = null;
		for (int attempt = 1; attempt <= attempts; attempt++) {
			try {
				generate.generate(signal);
				return;
			} catch (RuntimeException exception) {
				last = exception;
				LOG.warn("Job for lot {} failed on attempt {} of {}.", signal.lotId(), attempt, attempts);
				pause(backoff.multipliedBy(1L << (attempt - 1)));
			}
		}
		throw new AmqpRejectAndDontRequeueException("The job failed " + attempts + " times.", last);
	}

	private static void pause(Duration duration) {
		try {
			Thread.sleep(duration.toMillis());
		} catch (InterruptedException exception) {
			Thread.currentThread().interrupt();
		}
	}
}
