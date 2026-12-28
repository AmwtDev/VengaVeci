package com.vengaveci.sales.adapter.out.messaging;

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

import com.vengaveci.sales.application.port.out.EventPublisher;
import com.vengaveci.sales.application.port.out.SalesOutbox;
import com.vengaveci.sales.application.usecase.OutboxRelay;
import com.vengaveci.sales.application.usecase.RecordSaleUseCase;

import software.amazon.awssdk.core.exception.SdkException;

/** Runs the outbox relay on a fixed delay. Off when sales.outbox.relay.enabled is false. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "sales.outbox.relay.enabled", havingValue = "true", matchIfMissing = true)
class OutboxRelayScheduler {

	private static final Logger LOG = LoggerFactory.getLogger(OutboxRelayScheduler.class);

	private final OutboxRelay relay;

	OutboxRelayScheduler(
			SalesOutbox outbox,
			EventPublisher publisher,
			Clock clock,
			@Value("${sales.outbox.relay.topic.sale-recorded:sale.recorded.v1}") String saleRecordedTopic,
			@Value("${sales.outbox.relay.batch-size:50}") int batchSize) {
		this.relay = new OutboxRelay(outbox, publisher,
				Map.of(RecordSaleUseCase.EVENT_TYPE, saleRecordedTopic), clock, batchSize);
	}

	@Bean
	OutboxRelay outboxRelay() {
		return relay;
	}

	@Scheduled(fixedDelayString = "${sales.outbox.relay.interval:1s}")
	void run() {
		try {
			relay.publishPending();
		} catch (SdkException exception) {
			// The table is missing or DynamoDB is unreachable; readiness already reports it. Try again next run.
			LOG.warn("The outbox could not be read: {}", exception.getMessage());
		}
	}
}
