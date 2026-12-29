package com.vengaveci.storefront.adapter.out.messaging;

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

import com.vengaveci.storefront.application.port.out.EventPublisher;
import com.vengaveci.storefront.application.port.out.OrdersOutbox;
import com.vengaveci.storefront.application.usecase.OrderEvents;
import com.vengaveci.storefront.application.usecase.OutboxRelay;

/**
 * Runs the outbox relay on a fixed delay, one transaction per run. Off when storefront.outbox.relay.enabled is
 * false.
 */
@Configuration
@EnableScheduling
@ConditionalOnProperty(name = "storefront.outbox.relay.enabled", havingValue = "true", matchIfMissing = true)
class OutboxRelayScheduler {

	private static final Logger LOG = LoggerFactory.getLogger(OutboxRelayScheduler.class);

	private final OutboxRelay relay;
	private final TransactionTemplate transaction;

	OutboxRelayScheduler(
			OrdersOutbox outbox,
			EventPublisher publisher,
			Clock clock,
			PlatformTransactionManager transactionManager,
			@Value("${storefront.outbox.relay.topic.order-created:order.created.v1}") String createdTopic,
			@Value("${storefront.outbox.relay.topic.order-status-changed:order.status-changed.v1}") String changedTopic,
			@Value("${storefront.outbox.relay.topic.order-picked-up:order.picked-up.v1}") String pickedUpTopic,
			@Value("${storefront.outbox.relay.batch-size:50}") int batchSize) {
		this.relay = new OutboxRelay(outbox, publisher, Map.of(
				OrderEvents.CREATED, createdTopic,
				OrderEvents.STATUS_CHANGED, changedTopic,
				OrderEvents.PICKED_UP, pickedUpTopic), clock, batchSize);
		this.transaction = new TransactionTemplate(transactionManager);
	}

	@Bean
	OutboxRelay outboxRelay() {
		return relay;
	}

	@Scheduled(fixedDelayString = "${storefront.outbox.relay.interval:1s}")
	void run() {
		try {
			transaction.executeWithoutResult(status -> relay.publishPending());
		} catch (DataAccessException | TransactionException exception) {
			// The database is unreachable; readiness already reports it. Try again on the next run.
			LOG.warn("The outbox could not be read: {}", exception.getMessage());
		}
	}
}
