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

/** A sale lowers stock once, however often its event is delivered. */
class ApplySaleUseCaseTests {

	private static final Instant NOW = Instant.parse("2026-12-28T16:00:00Z");
	private static final UUID TENANT = UUID.randomUUID();
	private static final UUID RICE = UUID.fromString("00000000-0000-0000-0000-00000000000a");
	private static final UUID BREAD = UUID.fromString("00000000-0000-0000-0000-000000000001");

	private final InMemoryStockLedger ledger = new InMemoryStockLedger();
	private final ApplySaleUseCase applySale = new ApplySaleUseCase(ledger, Clock.fixed(NOW, ZoneOffset.UTC));
	private final StockQueryUseCase query = new StockQueryUseCase(ledger);

	private static SaleRecordedEvent sale(UUID eventId, SaleRecordedEvent.Line... lines) {
		return new SaleRecordedEvent(eventId, TENANT, UUID.randomUUID(), "corr-1", NOW, List.of(lines));
	}

	private static SaleRecordedEvent.Line line(UUID product, String quantity) {
		return new SaleRecordedEvent.Line(product, new BigDecimal(quantity));
	}

	@Test
	void aSaleLowersEachProductWithOneSaleMovement() {
		new RecordReceiptUseCase(ledger, Clock.fixed(NOW, ZoneOffset.UTC)).record(TENANT, "owner", "c", null,
				new NewReceipt(null, null, List.of(new ReceiptLine(RICE, new BigDecimal("10"), 90, null))));
		ledger.receiveOrder.clear();

		SaleRecordedEvent event = sale(UUID.randomUUID(), line(RICE, "2"), line(BREAD, "3"), line(RICE, "0.5"));
		assertTrue(applySale.apply(event));

		assertEquals(new BigDecimal("7.500"), query.kardex(TENANT, RICE, null, 10).onHand());
		Movement latest = query.kardex(TENANT, RICE, null, 10).movements().get(0);
		assertEquals(MovementType.SALE, latest.type());
		assertEquals(new BigDecimal("-2.500"), latest.quantityDelta().setScale(3));
		assertEquals("SALE", latest.referenceType());
		assertEquals(event.saleId().toString(), latest.referenceId());
		// A product never received goes below zero rather than losing the sale.
		assertEquals(new BigDecimal("-3.000"), query.kardex(TENANT, BREAD, null, 10).onHand());
		assertEquals(List.of(BREAD, RICE), ledger.receiveOrder);
	}

	@Test
	void aRedeliveredEventChangesNothing() {
		UUID eventId = UUID.randomUUID();
		SaleRecordedEvent event = sale(eventId, line(RICE, "1"));
		assertTrue(applySale.apply(event));
		assertFalse(applySale.apply(event));
		assertEquals(1, ledger.movements.size());
		assertEquals(new BigDecimal("-1.000"), query.kardex(TENANT, RICE, null, 10).onHand());
	}
}
