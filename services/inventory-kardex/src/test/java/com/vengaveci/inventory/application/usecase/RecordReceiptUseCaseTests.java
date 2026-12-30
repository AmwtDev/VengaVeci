package com.vengaveci.inventory.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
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

import com.vengaveci.inventory.application.exception.IdempotencyKeyReusedException;
import com.vengaveci.inventory.application.exception.InvalidRequestException;
import com.vengaveci.inventory.domain.KardexPage;
import com.vengaveci.inventory.domain.MovementType;
import com.vengaveci.inventory.domain.ReceiptLine;
import com.vengaveci.inventory.domain.StockReceipt;

/** Receipt and ledger rules without Spring: idempotency, balances, ordering, the outbox event, and paging. */
class RecordReceiptUseCaseTests {

	private static final Instant NOW = Instant.parse("2026-12-28T15:00:00Z");
	private static final UUID TENANT_A = UUID.randomUUID();
	private static final UUID TENANT_B = UUID.randomUUID();
	private static final UUID RICE = UUID.fromString("00000000-0000-0000-0000-00000000000a");
	private static final UUID BREAD = UUID.fromString("00000000-0000-0000-0000-000000000001");

	private final InMemoryStockLedger ledger = new InMemoryStockLedger();
	private final RecordReceiptUseCase useCase =
			new RecordReceiptUseCase(ledger, Clock.fixed(NOW, ZoneOffset.UTC));
	private final StockQueryUseCase query = new StockQueryUseCase(ledger);

	private static ReceiptLine line(UUID productId, String quantity, long cost) {
		return new ReceiptLine(productId, new BigDecimal(quantity), cost, null);
	}

	private ReceiptResult record(UUID tenantId, String key, ReceiptLine... lines) {
		return useCase.record(tenantId, "owner-1", "corr-1", key, new NewReceipt("Factura 1", null, List.of(lines)));
	}

	@Test
	void eachLineBecomesALotAndRaisesTheBalanceInLineOrder() {
		StockReceipt receipt = record(TENANT_A, null,
				line(RICE, "10", 90), line(BREAD, "30", 10), line(RICE, "2.5", 95)).receipt();

		assertEquals(3, receipt.lots().size());
		assertEquals(List.of(1, 2, 3), receipt.lots().stream().map(lot -> lot.lineNumber()).toList());
		assertEquals(new BigDecimal("12.500"), receipt.lots().get(2).balanceAfter());
		assertEquals(new BigDecimal("30.000"), receipt.lots().get(1).balanceAfter());
		assertEquals(NOW, receipt.receivedAt());
		// Balances are raised in product order to avoid lock cycles between concurrent receipts.
		assertEquals(List.of(BREAD, RICE, RICE), ledger.receiveOrder);
	}

	@Test
	void sameKeyAndSameRequestReturnsTheFirstReceiptWithoutRecordingAgain() {
		ReceiptResult first = record(TENANT_A, "factura-001", line(RICE, "10", 90));
		ReceiptResult second = record(TENANT_A, "factura-001", line(RICE, "10", 90));

		assertFalse(first.replayed());
		assertTrue(second.replayed());
		assertEquals(first.receipt().id(), second.receipt().id());
		assertEquals(first.receipt().lots(), second.receipt().lots());
		assertEquals(1, ledger.movements.size());
		assertEquals(1, ledger.outbox.size());
	}

	@Test
	void sameKeyWithADifferentRequestIsAConflictAndRecordsNothing() {
		record(TENANT_A, "factura-001", line(RICE, "10", 90));
		assertThrows(IdempotencyKeyReusedException.class,
				() -> record(TENANT_A, "factura-001", line(RICE, "11", 90)));
		assertEquals(1, ledger.movements.size());
	}

	@Test
	void keysAreScopedToTheTenant() {
		ReceiptResult tenantA = record(TENANT_A, "factura-001", line(RICE, "10", 90));
		ReceiptResult tenantB = record(TENANT_B, "factura-001", line(RICE, "10", 90));
		assertFalse(tenantB.replayed());
		assertNotEquals(tenantA.receipt().id(), tenantB.receipt().id());
		assertEquals(new BigDecimal("10.000"), query.kardex(TENANT_B, RICE, null, 10).onHand());
	}

	@Test
	void receivedAtInTheFutureIsRejectedButTheAllowedClockSkewIsNot() {
		InvalidRequestException exception = assertThrows(InvalidRequestException.class, () -> useCase.record(
				TENANT_A, "owner-1", "corr-1", null,
				new NewReceipt(null, NOW.plusSeconds(301), List.of(line(RICE, "1", 1)))));
		assertEquals(List.of("receivedAt"), exception.fields());

		StockReceipt receipt = useCase.record(TENANT_A, "owner-1", "corr-1", null,
				new NewReceipt(null, NOW.plusSeconds(60), List.of(line(RICE, "1", 1)))).receipt();
		assertEquals(NOW.plusSeconds(60), receipt.receivedAt());
	}

	@Test
	void stockReceivedEventFollowsTheCatalogEnvelope() {
		StockReceipt receipt = useCase.record(TENANT_A, "owner-1", "corr-7", null, new NewReceipt(null, null,
				List.of(new ReceiptLine(RICE, new BigDecimal("2.5"), 95, LocalDate.parse("2027-02-01"))))).receipt();

		Map<String, Object> envelope = ledger.outbox.get(0);
		assertEquals("StockReceived.v1", envelope.get("eventType"));
		assertEquals(1, envelope.get("schemaVersion"));
		assertEquals(TENANT_A.toString(), envelope.get("tenantId"));
		assertEquals("StockReceipt", envelope.get("aggregateType"));
		assertEquals(receipt.id().toString(), envelope.get("aggregateId"));
		assertEquals("corr-7", envelope.get("correlationId"));
		assertNull(envelope.get("causationId"));
		assertEquals("inventory-kardex", envelope.get("producer"));
		Map<?, ?> payload = (Map<?, ?>) envelope.get("payload");
		Map<?, ?> eventLine = (Map<?, ?>) ((List<?>) payload.get("lines")).get(0);
		assertEquals("2.500", eventLine.get("quantity"));
		assertEquals(95L, eventLine.get("unitCostCents"));
		assertEquals("2027-02-01", eventLine.get("expiresOn"));
	}

	@Test
	void requestHashIgnoresScaleButNotContent() {
		NewReceipt a = new NewReceipt("F1", null, List.of(line(RICE, "2.5", 95)));
		NewReceipt b = new NewReceipt("F1", null, List.of(line(RICE, "2.500", 95)));
		NewReceipt c = new NewReceipt("F2", null, List.of(line(RICE, "2.5", 95)));
		assertEquals(RecordReceiptUseCase.requestHash(a), RecordReceiptUseCase.requestHash(b));
		assertNotEquals(RecordReceiptUseCase.requestHash(a), RecordReceiptUseCase.requestHash(c));
	}

	@Test
	void kardexPagesNewestFirstAndUnknownProductsHaveNoStock() {
		for (int index = 1; index <= 5; index++) {
			record(TENANT_A, null, line(RICE, Integer.toString(index), 90));
		}
		KardexPage first = query.kardex(TENANT_A, RICE, null, 2);
		assertEquals(new BigDecimal("15.000"), first.onHand());
		assertEquals(List.of(new BigDecimal("5.000"), new BigDecimal("4.000")),
				first.movements().stream().map(movement -> movement.quantityDelta()).toList());
		assertEquals(MovementType.RECEIPT, first.movements().get(0).type());

		KardexPage second = query.kardex(TENANT_A, RICE, first.nextCursor(), 2);
		KardexPage last = query.kardex(TENANT_A, RICE, second.nextCursor(), 2);
		assertEquals(1, last.movements().size());
		assertNull(last.nextCursor());

		KardexPage unknown = query.kardex(TENANT_A, UUID.randomUUID(), null, 10);
		assertEquals(new BigDecimal("0.000"), unknown.onHand());
		assertTrue(unknown.movements().isEmpty());
		assertTrue(query.kardex(TENANT_B, RICE, null, 10).movements().isEmpty());
	}
}
