package com.vengaveci.promotions.application.usecase;

import java.time.Clock;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.vengaveci.promotions.application.port.out.EventPublisher;
import com.vengaveci.promotions.application.port.out.PromotionsOutbox;
import com.vengaveci.promotions.application.port.out.PromotionsOutbox.PendingEvent;

/**
 * Publishes pending outbox events to Kafka (MSK) and marks each one published after the broker acknowledges it.
 * Delivery is at least once: a crash between the acknowledgement and the mark publishes the event again, which
 * consumers absorb because they deduplicate by eventId (03 Event Catalog, section 5). A failed event stays
 * pending and is retried on the next run; decisions keep being saved while Kafka is down.
 */
public class OutboxRelay {

	private static final Logger LOG = LoggerFactory.getLogger(OutboxRelay.class);

	private final PromotionsOutbox outbox;
	private final EventPublisher publisher;
	private final Map<String, String> topics;
	private final Clock clock;
	private final int batchSize;

	public OutboxRelay(PromotionsOutbox outbox, EventPublisher publisher, Map<String, String> topics, Clock clock,
			int batchSize) {
		this.outbox = outbox;
		this.publisher = publisher;
		this.topics = Map.copyOf(topics);
		this.clock = clock;
		this.batchSize = batchSize;
	}

	/** Returns how many events were published in this run. */
	public int publishPending() {
		int published = 0;
		for (PendingEvent event : outbox.findPending(batchSize)) {
			String topic = topics.get(event.eventType());
			if (topic == null) {
				LOG.error("No topic is configured for event type {}; event {} stays pending.",
						event.eventType(), event.eventId());
				outbox.recordFailedAttempt(event);
				continue;
			}
			try {
				publisher.publish(topic, event.tenantId(), event.envelopeJson());
			} catch (RuntimeException exception) {
				LOG.warn("Event {} could not be published (attempt {}); it stays pending: {}",
						event.eventId(), event.attempts() + 1, exception.getMessage());
				outbox.recordFailedAttempt(event);
				// Keep order per run: stop at the first failure instead of skipping ahead.
				break;
			}
			if (outbox.markPublished(event, clock.instant())) {
				published++;
			}
		}
		return published;
	}
}
