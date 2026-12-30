package com.vengaveci.promotions.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

import com.vengaveci.promotions.application.port.out.EventPublisher;
import com.vengaveci.promotions.application.port.out.PromotionsOutbox;

/** The relay publishes in order, marks only acknowledged events, and keeps failures pending. */
class OutboxRelayTests {

	private static final Instant NOW = Instant.parse("2026-12-28T16:00:00Z");

	private final FakeOutbox outbox = new FakeOutbox();
	private final FakePublisher publisher = new FakePublisher();
	private final OutboxRelay relay = new OutboxRelay(outbox, publisher,
			Map.of("PromotionApproved.v1", "promotion.approved.v1"), Clock.fixed(NOW, ZoneOffset.UTC), 10);

	private static PromotionsOutbox.PendingEvent event(String id, String type) {
		return new PromotionsOutbox.PendingEvent("TENANT#t1", "OUTBOX#" + id, id, type, "t1", "{\"eventId\":\"" + id + "\"}", 0);
	}

	@Test
	void publishesPendingEventsKeyedByTenantAndMarksThem() {
		outbox.add(event("e1", "PromotionApproved.v1"));
		outbox.add(event("e2", "PromotionApproved.v1"));

		assertEquals(2, relay.publishPending());
		assertEquals(List.of("promotion.approved.v1|t1|{\"eventId\":\"e1\"}", "promotion.approved.v1|t1|{\"eventId\":\"e2\"}"),
				publisher.sent);
		assertTrue(outbox.pending.isEmpty());
		assertEquals(NOW, outbox.publishedAt.get("e1"));
	}

	@Test
	void aBrokerFailureKeepsTheEventAndTheRestPendingAndCountsTheAttempt() {
		outbox.add(event("e1", "PromotionApproved.v1"));
		outbox.add(event("e2", "PromotionApproved.v1"));
		publisher.failing = true;

		assertEquals(0, relay.publishPending());
		assertEquals(2, outbox.pending.size());
		assertEquals(1, outbox.attempts.get("e1"));
		assertEquals(null, outbox.attempts.get("e2"));

		publisher.failing = false;
		assertEquals(2, relay.publishPending());
		assertTrue(outbox.pending.isEmpty());
	}

	@Test
	void anEventWithNoConfiguredTopicStaysPendingAndDoesNotBlockTheOthers() {
		outbox.add(event("e1", "Unknown.v1"));
		outbox.add(event("e2", "PromotionApproved.v1"));

		assertEquals(1, relay.publishPending());
		assertEquals(List.of("e1"), new ArrayList<>(outbox.pending.keySet()));
		assertEquals(1, outbox.attempts.get("e1"));
	}

	@Test
	void anEventAnotherRelayAlreadyMarkedIsNotCountedTwice() {
		outbox.add(event("e1", "PromotionApproved.v1"));
		outbox.markedElsewhere = true;
		assertEquals(0, relay.publishPending());
		assertEquals(1, publisher.sent.size());
	}

	private static final class FakeOutbox implements PromotionsOutbox {

		final Map<String, PendingEvent> pending = new LinkedHashMap<>();
		final Map<String, Instant> publishedAt = new HashMap<>();
		final Map<String, Integer> attempts = new HashMap<>();
		boolean markedElsewhere;

		void add(PendingEvent event) {
			pending.put(event.eventId(), event);
		}

		@Override
		public List<PendingEvent> findPending(int limit) {
			return pending.values().stream().limit(limit).toList();
		}

		@Override
		public boolean markPublished(PendingEvent event, Instant at) {
			pending.remove(event.eventId());
			if (markedElsewhere) {
				return false;
			}
			publishedAt.put(event.eventId(), at);
			return true;
		}

		@Override
		public void recordFailedAttempt(PendingEvent event) {
			attempts.merge(event.eventId(), 1, Integer::sum);
		}
	}

	private static final class FakePublisher implements EventPublisher {

		final List<String> sent = new ArrayList<>();
		boolean failing;

		@Override
		public void publish(String topic, String key, String value) {
			if (failing) {
				throw new IllegalStateException("broker down");
			}
			sent.add(topic + "|" + key + "|" + value);
		}
	}
}
