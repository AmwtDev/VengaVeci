package com.vengaveci.promotions.adapter.out.messaging;

import java.time.Clock;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import com.vengaveci.promotions.application.port.out.EventPublisher;
import com.vengaveci.promotions.application.port.out.PromotionsOutbox;
import com.vengaveci.promotions.application.usecase.OutboxRelay;
import com.vengaveci.promotions.application.usecase.PromotionDecisionUseCase;

import software.amazon.awssdk.core.exception.SdkException;

/** Runs the outbox relay on a fixed delay. Off when promotions.outbox.relay.enabled is false. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "promotions.outbox.relay.enabled", havingValue = "true", matchIfMissing = true)
class OutboxRelayScheduler {

	private static final Logger LOG = LoggerFactory.getLogger(OutboxRelayScheduler.class);

	private final OutboxRelay relay;

	OutboxRelayScheduler(
			PromotionsOutbox outbox,
			EventPublisher publisher,
			Clock clock,
			@Value("${promotions.outbox.relay.topic.promotion-approved:promotion.approved.v1}") String approvedTopic,
			@Value("${promotions.outbox.relay.topic.promotion-published:promotion.published.v1}") String publishedTopic,
			@Value("${promotions.outbox.relay.batch-size:50}") int batchSize) {
		this.relay = new OutboxRelay(outbox, publisher, Map.of(
				PromotionDecisionUseCase.APPROVED_EVENT, approvedTopic,
				PromotionDecisionUseCase.PUBLISHED_EVENT, publishedTopic), clock, batchSize);
	}

	@Bean
	OutboxRelay outboxRelay() {
		return relay;
	}

	@Scheduled(fixedDelayString = "${promotions.outbox.relay.interval:1s}")
	void run() {
		try {
			relay.publishPending();
		} catch (SdkException exception) {
			// The table is missing or DynamoDB is unreachable; readiness already reports it. Try again next run.
			LOG.warn("The outbox could not be read: {}", exception.getMessage());
		}
	}
}
