package com.vengaveci.waste.adapter.out.messaging;

import java.time.Clock;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.dao.DataAccessException;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;

import com.vengaveci.waste.application.port.out.EventPublisher;
import com.vengaveci.waste.application.port.out.WasteOutbox;
import com.vengaveci.waste.application.usecase.OutboxRelay;
import com.vengaveci.waste.application.usecase.WasteUseCase;

/** Runs the outbox relay on a fixed delay, one transaction per run. Off when waste.outbox.relay.enabled is false. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "waste.outbox.relay.enabled", havingValue = "true", matchIfMissing = true)
class OutboxRelayScheduler {

	private static final Logger LOG = LoggerFactory.getLogger(OutboxRelayScheduler.class);

	private final OutboxRelay relay;
	private final TransactionTemplate transaction;

	OutboxRelayScheduler(
			WasteOutbox outbox,
			EventPublisher publisher,
			Clock clock,
			PlatformTransactionManager transactionManager,
			@Value("${waste.outbox.relay.topic.waste-recorded:waste.recorded.v1}") String wasteRecordedTopic,
			@Value("${waste.outbox.relay.batch-size:50}") int batchSize) {
		this.relay = new OutboxRelay(outbox, publisher,
				Map.of(WasteUseCase.EVENT_TYPE, wasteRecordedTopic), clock, batchSize);
		this.transaction = new TransactionTemplate(transactionManager);
	}

	@Bean
	OutboxRelay outboxRelay() {
		return relay;
	}

	@Scheduled(fixedDelayString = "${waste.outbox.relay.interval:1s}")
	void run() {
		try {
			transaction.executeWithoutResult(status -> relay.publishPending());
		} catch (DataAccessException | TransactionException exception) {
			// The database is unreachable; readiness already reports it. Try again on the next run.
			LOG.warn("The outbox could not be read: {}", exception.getMessage());
		}
	}
}
