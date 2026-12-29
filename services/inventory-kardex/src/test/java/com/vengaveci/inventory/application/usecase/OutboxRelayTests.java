package com.vengaveci.inventory.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.vengaveci.inventory.application.port.out.InventoryOutbox;

class OutboxRelayTests {

	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-29T20:00:00Z"), ZoneOffset.UTC);
	private static final Map<String, String> TOPICS = Map.of(
			RecordReceiptUseCase.EVENT_TYPE, "stock.received.v1",
			DetectStockRiskUseCase.EVENT_TYPE, "stock.risk-detected.v1");

	@Test
	void sendsEachTypeToItsTopicInOrderAndStopsAtTheFirstFailure() {
		InventoryOutbox.PendingEvent receipt = event(RecordReceiptUseCase.EVENT_TYPE, "{1}");
		InventoryOutbox.PendingEvent risk = event(DetectStockRiskUseCase.EVENT_TYPE, "{2}");
		InventoryOutbox.PendingEvent failing = event(RecordReceiptUseCase.EVENT_TYPE, "{3}");
		InventoryOutbox.PendingEvent after = event(RecordReceiptUseCase.EVENT_TYPE, "{4}");
		FakeOutbox outbox = new FakeOutbox(List.of(receipt, risk, failing, after));
		List<String> sent = new ArrayList<>();
		OutboxRelay relay = new OutboxRelay(outbox, (topic, key, value) -> {
			if (value.equals("{3}")) {
				throw new IllegalStateException("broker down");
			}
			sent.add(topic + "|" + key + "|" + value);
		}, TOPICS, CLOCK, 50);

		assertEquals(2, relay.publishPending());
		assertEquals(List.of("stock.received.v1|tenant|{1}", "stock.risk-detected.v1|tenant|{2}"), sent);
		assertEquals(Set.of(receipt.eventId(), risk.eventId()), outbox.published);
		assertEquals(List.of(failing.eventId()), outbox.failed);
	}

	@Test
	void anEventWithoutATopicStaysPending() {
		InventoryOutbox.PendingEvent unknown = event("Unknown.v1", "{}");
		FakeOutbox outbox = new FakeOutbox(List.of(unknown));
		OutboxRelay relay = new OutboxRelay(outbox, (topic, key, value) -> {
			throw new AssertionError("nothing to publish");
		}, TOPICS, CLOCK, 50);
		assertEquals(0, relay.publishPending());
		assertEquals(List.of(unknown.eventId()), outbox.failed);
	}

	private static InventoryOutbox.PendingEvent event(String type, String json) {
		return new InventoryOutbox.PendingEvent(UUID.randomUUID(), type, "tenant", json, 0);
	}

	private static final class FakeOutbox implements InventoryOutbox {

		private final List<PendingEvent> pending;
		private final Set<UUID> published = new HashSet<>();
		private final List<UUID> failed = new ArrayList<>();

		FakeOutbox(List<PendingEvent> pending) {
			this.pending = pending;
		}

		@Override
		public List<PendingEvent> findPending(int limit) {
			return pending;
		}

		@Override
		public void markPublished(PendingEvent event, Instant publishedAt) {
			published.add(event.eventId());
		}

		@Override
		public void recordFailedAttempt(PendingEvent event) {
			failed.add(event.eventId());
		}
	}
}
