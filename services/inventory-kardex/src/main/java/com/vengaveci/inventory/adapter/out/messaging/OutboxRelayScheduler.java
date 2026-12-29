package com.vengaveci.inventory.adapter.out.messaging;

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

import com.vengaveci.inventory.application.port.out.EventPublisher;
import com.vengaveci.inventory.application.port.out.InventoryOutbox;
import com.vengaveci.inventory.application.usecase.DetectStockRiskUseCase;
import com.vengaveci.inventory.application.usecase.OutboxRelay;
import com.vengaveci.inventory.application.usecase.RecordReceiptUseCase;

/** Runs the outbox relay on a fixed delay, one transaction per run. Off when inventory.outbox.relay.enabled is false. */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "inventory.outbox.relay.enabled", havingValue = "true", matchIfMissing = true)
class OutboxRelayScheduler {

	private static final Logger LOG = LoggerFactory.getLogger(OutboxRelayScheduler.class);

	private final OutboxRelay relay;
	private final TransactionTemplate transaction;

	OutboxRelayScheduler(
			InventoryOutbox outbox,
			EventPublisher publisher,
			Clock clock,
			PlatformTransactionManager transactionManager,
			@Value("${inventory.outbox.relay.topic.stock-received:stock.received.v1}") String stockReceivedTopic,
			@Value("${inventory.outbox.relay.topic.stock-risk-detected:stock.risk-detected.v1}") String stockRiskTopic,
			@Value("${inventory.outbox.relay.batch-size:50}") int batchSize) {
		this.relay = new OutboxRelay(outbox, publisher, Map.of(
				RecordReceiptUseCase.EVENT_TYPE, stockReceivedTopic,
				DetectStockRiskUseCase.EVENT_TYPE, stockRiskTopic), clock, batchSize);
		this.transaction = new TransactionTemplate(transactionManager);
	}

	@Bean
	OutboxRelay outboxRelay() {
		return relay;
	}

	@Scheduled(fixedDelayString = "${inventory.outbox.relay.interval:1s}")
	void run() {
		try {
			transaction.executeWithoutResult(status -> relay.publishPending());
		} catch (DataAccessException | TransactionException exception) {
			// The database is unreachable; readiness already reports it. Try again on the next run.
			LOG.warn("The outbox could not be read: {}", exception.getMessage());
		}
	}
}
