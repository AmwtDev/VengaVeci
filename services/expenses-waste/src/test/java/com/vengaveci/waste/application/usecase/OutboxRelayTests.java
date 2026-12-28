package com.vengaveci.waste.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;

import com.vengaveci.waste.application.port.out.WasteOutbox;

class OutboxRelayTests {

	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-28T20:00:00Z"), ZoneOffset.UTC);

	@Test
	void publishesInOrderMarksEachAndStopsAtTheFirstFailure() {
		FakeOutbox outbox = new FakeOutbox(List.of(event(1), event(2), event(3)));
		List<String> sent = new ArrayList<>();
		OutboxRelay relay = new OutboxRelay(outbox, (topic, key, value) -> {
			if (value.equals("{2}")) {
				throw new IllegalStateException("broker down");
			}
			sent.add(topic + "|" + key + "|" + value);
		}, Map.of(WasteUseCase.EVENT_TYPE, "waste.recorded.v1"), CLOCK, 50);

		assertEquals(1, relay.publishPending());
		assertEquals(List.of("waste.recorded.v1|tenant|{1}"), sent);
		assertEquals(Set.of(1L), outbox.published);
		assertEquals(List.of(2L), outbox.failed);
	}

	@Test
	void anEventWithoutATopicStaysPending() {
		FakeOutbox outbox = new FakeOutbox(List.of(new WasteOutbox.PendingEvent(7, "e7", "Unknown.v1", "t", "{}", 0)));
		OutboxRelay relay = new OutboxRelay(outbox, (topic, key, value) -> {
			throw new AssertionError("nothing to publish");
		}, Map.of(WasteUseCase.EVENT_TYPE, "waste.recorded.v1"), CLOCK, 50);
		assertEquals(0, relay.publishPending());
		assertEquals(List.of(7L), outbox.failed);
	}

	private static WasteOutbox.PendingEvent event(long sequence) {
		return new WasteOutbox.PendingEvent(sequence, "e" + sequence, WasteUseCase.EVENT_TYPE, "tenant",
				"{" + sequence + "}", 0);
	}

	private static final class FakeOutbox implements WasteOutbox {

		private final List<PendingEvent> pending;
		private final Set<Long> published = new java.util.HashSet<>();
		private final List<Long> failed = new ArrayList<>();

		FakeOutbox(List<PendingEvent> pending) {
			this.pending = pending;
		}

		@Override
		public List<PendingEvent> findPending(int limit) {
			return pending;
		}

		@Override
		public void markPublished(PendingEvent event, Instant publishedAt) {
			published.add(event.sequence());
		}

		@Override
		public void recordFailedAttempt(PendingEvent event) {
			failed.add(event.sequence());
		}
	}
}
