package com.vengaveci.inventory.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.vengaveci.inventory.domain.Movement;
import com.vengaveci.inventory.domain.MovementType;
import com.vengaveci.inventory.domain.ReceiptLine;

/** Waste lowers stock once, however often its event is delivered. */
class ApplyWasteUseCaseTests {

	private static final Instant NOW = Instant.parse("2026-12-28T21:00:00Z");
	private static final Instant HAPPENED = Instant.parse("2026-12-28T15:00:00Z");
	private static final UUID TENANT = UUID.randomUUID();
	private static final UUID MILK = UUID.fromString("00000000-0000-0000-0000-00000000000b");
	private static final UUID BREAD = UUID.fromString("00000000-0000-0000-0000-000000000002");

	private final InMemoryStockLedger ledger = new InMemoryStockLedger();
	private final ApplyWasteUseCase applyWaste = new ApplyWasteUseCase(ledger, Clock.fixed(NOW, ZoneOffset.UTC));
	private final StockQueryUseCase query = new StockQueryUseCase(ledger);

	private static WasteRecordedEvent waste(UUID eventId, WasteRecordedEvent.Item... items) {
		return new WasteRecordedEvent(eventId, TENANT, UUID.randomUUID(), "corr-1", HAPPENED, List.of(items));
	}

	private static WasteRecordedEvent.Item item(UUID product, String quantity) {
		return new WasteRecordedEvent.Item(product, new BigDecimal(quantity));
	}

	@Test
	void wasteLowersEachProductWithOneWasteMovementAtTheTimeItHappened() {
		new RecordReceiptUseCase(ledger, Clock.fixed(NOW, ZoneOffset.UTC)).record(TENANT, "owner", "c", null,
				new NewReceipt(null, null, List.of(new ReceiptLine(MILK, new BigDecimal("12"), 90, null))));
		ledger.receiveOrder.clear();

		WasteRecordedEvent event = waste(UUID.randomUUID(), item(MILK, "2"), item(BREAD, "1"), item(MILK, "1"));
		assertTrue(applyWaste.apply(event));

		assertEquals(new BigDecimal("9.000"), query.kardex(TENANT, MILK, null, 10).onHand());
		Movement latest = query.kardex(TENANT, MILK, null, 10).movements().get(0);
		assertEquals(MovementType.WASTE, latest.type());
		assertEquals(new BigDecimal("-3.000"), latest.quantityDelta().setScale(3));
		assertEquals("WASTE_RECORD", latest.referenceType());
		assertEquals(event.wasteId().toString(), latest.referenceId());
		assertEquals(HAPPENED, latest.occurredAt());
		// Stock that was never received goes below zero rather than losing the record.
		assertEquals(new BigDecimal("-1.000"), query.kardex(TENANT, BREAD, null, 10).onHand());
		assertEquals(List.of(BREAD, MILK), ledger.receiveOrder);
	}

	@Test
	void aRedeliveredEventChangesNothing() {
		WasteRecordedEvent event = waste(UUID.randomUUID(), item(MILK, "1"));
		assertTrue(applyWaste.apply(event));
		assertFalse(applyWaste.apply(event));
		assertEquals(1, ledger.movements.size());
		assertEquals(new BigDecimal("-1.000"), query.kardex(TENANT, MILK, null, 10).onHand());
	}
}
