package com.vengaveci.waste.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.vengaveci.waste.application.exception.IdempotencyKeyReusedException;
import com.vengaveci.waste.application.exception.InvalidRequestException;
import com.vengaveci.waste.application.exception.WasteNotFoundException;
import com.vengaveci.waste.domain.WasteReason;
import com.vengaveci.waste.domain.WasteRecord;

class WasteUseCaseTests {

	private static final Instant NOW = Instant.parse("2026-12-28T20:00:00Z");
	private static final UUID TENANT_A = UUID.randomUUID();
	private static final UUID TENANT_B = UUID.randomUUID();
	private static final UUID MILK = UUID.randomUUID();
	private static final UUID BREAD = UUID.randomUUID();

	private final InMemoryStore.Waste store = new InMemoryStore.Waste();
	private final WasteUseCase useCase = new WasteUseCase(store, Clock.fixed(NOW, ZoneOffset.UTC));

	private static NewWaste waste(Instant occurredAt, NewWaste.Item... items) {
		return new NewWaste(null, occurredAt, "Nevera", List.of(items));
	}

	private static NewWaste.Item item(UUID product, String quantity, WasteReason reason) {
		return new NewWaste.Item(product, new BigDecimal(quantity), reason);
	}

	@Test
	void recordsWasteAndWritesOneWasteRecordedEvent() {
		Recorded<WasteRecord> result = useCase.record(TENANT_A, "cashier", "corr-1", null,
				waste(null, item(MILK, "3", WasteReason.EXPIRED), item(BREAD, "0.5", WasteReason.DAMAGED)));
		assertFalse(result.replayed());
		assertEquals(NOW, result.value().occurredAt());
		assertEquals(new BigDecimal("0.500"), result.value().items().get(1).quantity());

		assertEquals(1, store.outbox.size());
		Map<String, Object> envelope = store.outbox.get(0);
		assertEquals("WasteRecorded.v1", envelope.get("eventType"));
		assertEquals(TENANT_A.toString(), envelope.get("tenantId"));
		assertEquals(result.value().id().toString(), envelope.get("aggregateId"));
		assertEquals("corr-1", envelope.get("correlationId"));
		assertEquals("expenses-waste", envelope.get("producer"));
		Map<?, ?> payload = (Map<?, ?>) envelope.get("payload");
		List<?> items = (List<?>) payload.get("items");
		assertEquals(2, items.size());
		assertEquals("3.000", ((Map<?, ?>) items.get(0)).get("quantity"));
		assertEquals("EXPIRED", ((Map<?, ?>) items.get(0)).get("reason"));
		assertNull(payload.get("storeId"));
	}

	@Test
	void replayWritesNoSecondEventAndAChangedBodyIsAConflict() {
		NewWaste body = waste(null, item(MILK, "1", WasteReason.SPOILED));
		Recorded<WasteRecord> first = useCase.record(TENANT_A, "owner", "c1", "m-1", body);
		Recorded<WasteRecord> again = useCase.record(TENANT_A, "owner", "c2", "m-1",
				waste(null, item(MILK, "1.000", WasteReason.SPOILED)));
		assertTrue(again.replayed());
		assertEquals(first.value().id(), again.value().id());
		assertEquals(1, store.outbox.size());
		assertThrows(IdempotencyKeyReusedException.class, () -> useCase.record(TENANT_A, "owner", "c3", "m-1",
				waste(null, item(MILK, "2", WasteReason.SPOILED))));
	}

	@Test
	void rejectsFutureTimesAndInvalidQuantities() {
		InvalidRequestException future = assertThrows(InvalidRequestException.class, () -> useCase.record(
				TENANT_A, "owner", "c", null,
				waste(NOW.plusSeconds(600), item(MILK, "1", WasteReason.EXPIRED))));
		assertEquals(List.of("occurredAt"), future.fields());
		InvalidRequestException quantity = assertThrows(InvalidRequestException.class, () -> useCase.record(
				TENANT_A, "owner", "c", null,
				waste(null, item(MILK, "1", WasteReason.EXPIRED), item(BREAD, "0.0001", WasteReason.EXPIRED))));
		assertEquals(List.of("items[1].quantity"), quantity.fields());
		assertTrue(store.outbox.isEmpty());
	}

	@Test
	void listUsesTheStoresCalendarDaysAndTenantsAreIsolated() {
		// 2026-12-28 23:30 in Quito is 2026-12-29 04:30 UTC.
		useCase.record(TENANT_A, "owner", "c", null,
				waste(Instant.parse("2026-12-28T04:30:00Z"), item(MILK, "1", WasteReason.EXPIRED)));
		useCase.record(TENANT_A, "owner", "c", null,
				waste(Instant.parse("2026-12-28T19:00:00Z"), item(MILK, "1", WasteReason.EXPIRED)));
		Recorded<WasteRecord> other = useCase.record(TENANT_B, "owner", "c", null,
				waste(null, item(MILK, "1", WasteReason.EXPIRED)));
		LocalDate day = LocalDate.parse("2026-12-28");
		assertEquals(1, useCase.list(TENANT_A, day, day, null, 50).items().size());
		assertEquals(2, useCase.list(TENANT_A, null, null, null, 50).items().size());
		assertThrows(WasteNotFoundException.class, () -> useCase.get(TENANT_A, other.value().id()));
	}
}
