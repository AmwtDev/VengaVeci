package com.vengaveci.sales.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.vengaveci.sales.application.exception.CatalogUnavailableException;
import com.vengaveci.sales.application.exception.IdempotencyKeyReusedException;
import com.vengaveci.sales.application.exception.PriceMismatchException;
import com.vengaveci.sales.application.exception.ProductNotForSaleException;
import com.vengaveci.sales.application.exception.SaleNotFoundException;
import com.vengaveci.sales.application.port.out.CatalogPrices;
import com.vengaveci.sales.application.port.out.SalesRepository.IdempotencyRecord;
import com.vengaveci.sales.domain.PaymentMethod;
import com.vengaveci.sales.domain.Sale;
import com.vengaveci.sales.domain.SaleLine;
import com.vengaveci.sales.domain.SalePage;
import com.vengaveci.sales.domain.SaleStatus;

/** Sale rules without Spring: price authority, idempotency, totals, the outbox event, and paging. */
class RecordSaleUseCaseTests {

	private static final Instant NOW = Instant.parse("2026-12-28T15:00:00Z");
	private static final UUID TENANT_A = UUID.randomUUID();
	private static final UUID TENANT_B = UUID.randomUUID();
	private static final UUID RICE = UUID.randomUUID();
	private static final UUID TOMATO = UUID.randomUUID();
	private static final UUID DRAFT = UUID.randomUUID();

	private final InMemorySales store = new InMemorySales();
	private final FakeCatalog catalog = new FakeCatalog();
	private final RecordSaleUseCase useCase = new RecordSaleUseCase(store, catalog, Clock.fixed(NOW, ZoneOffset.UTC));
	private final SaleQueryUseCase query = new SaleQueryUseCase(store);

	RecordSaleUseCaseTests() {
		catalog.products.put(RICE, new CatalogPrices.CatalogProduct(RICE, "Arroz", 125, true));
		catalog.products.put(TOMATO, new CatalogPrices.CatalogProduct(TOMATO, "Tomate", 250, true));
		catalog.products.put(DRAFT, new CatalogPrices.CatalogProduct(DRAFT, "Borrador", 100, false));
	}

	private static NewSale sale(NewSale.Line... lines) {
		return new NewSale(null, PaymentMethod.CASH, null, List.of(lines));
	}

	private static NewSale.Line line(UUID product, String quantity, long price) {
		return new NewSale.Line(product, new BigDecimal(quantity), price);
	}

	private SaleResult record(UUID tenantId, String key, NewSale request) {
		return useCase.record(tenantId, "cashier-1", "corr-1", "token", key, request);
	}

	@Test
	void pricesComeFromTheCatalogAndTheTotalIsTheSumOfTheLines() {
		Sale recorded = record(TENANT_A, "k1", sale(line(RICE, "2", 125), line(TOMATO, "0.333", 250))).sale();

		assertEquals(SaleStatus.RECORDED, recorded.status());
		assertEquals(List.of(250L, 83L), recorded.lines().stream().map(SaleLine::lineTotalCents).toList());
		assertEquals(333, recorded.totalCents());
		assertEquals("Arroz", recorded.lines().get(0).productName());
		assertEquals(NOW, recorded.occurredAt());
		assertEquals(7, recorded.id().version());
		assertEquals(List.of("token"), catalog.tokens);
	}

	@Test
	void aClientPriceThatDiffersFromTheCatalogIsAConflictNamingTheLine() {
		PriceMismatchException exception = assertThrows(PriceMismatchException.class,
				() -> record(TENANT_A, "k1", sale(line(RICE, "1", 125), line(TOMATO, "1", 240))));
		assertEquals(List.of("items[1].clientUnitPriceCents"), exception.fields());
		assertTrue(store.sales.isEmpty());
		assertTrue(store.outbox.isEmpty());
	}

	@Test
	void unknownOrUnpublishedProductsAreNotForSale() {
		ProductNotForSaleException exception = assertThrows(ProductNotForSaleException.class,
				() -> record(TENANT_A, "k1", sale(line(UUID.randomUUID(), "1", 1), line(DRAFT, "1", 100))));
		assertEquals(List.of("items[0].productId", "items[1].productId"), exception.fields());
		assertTrue(store.sales.isEmpty());
	}

	@Test
	void sameKeyAndSameRequestReturnsTheFirstSaleWithoutReadingTheCatalogAgain() {
		SaleResult first = record(TENANT_A, "k1", sale(line(RICE, "2.5", 125)));
		catalog.products.put(RICE, new CatalogPrices.CatalogProduct(RICE, "Arroz", 130, true));
		SaleResult second = record(TENANT_A, "k1", sale(line(RICE, "2.500", 125)));

		assertFalse(first.replayed());
		assertTrue(second.replayed());
		assertEquals(first.sale(), second.sale());
		assertEquals(1, catalog.calls);
		assertEquals(1, store.outbox.size());
	}

	@Test
	void sameKeyWithADifferentRequestIsAConflictAndRecordsNothing() {
		record(TENANT_A, "k1", sale(line(RICE, "1", 125)));
		assertThrows(IdempotencyKeyReusedException.class, () -> record(TENANT_A, "k1", sale(line(RICE, "2", 125))));
		assertEquals(1, store.sales.size());
	}

	@Test
	void keysAreScopedToTheTenant() {
		SaleResult a = record(TENANT_A, "k1", sale(line(RICE, "1", 125)));
		SaleResult b = record(TENANT_B, "k1", sale(line(RICE, "1", 125)));
		assertFalse(b.replayed());
		assertNotEquals(a.sale().id(), b.sale().id());
		assertThrows(SaleNotFoundException.class, () -> query.get(TENANT_B, a.sale().id()));
	}

	@Test
	void aConcurrentRequestWithTheSameKeyIsAnsweredAsAReplay() {
		NewSale request = sale(line(RICE, "1", 125));
		Sale winner = new Sale(UUID.randomUUID(), TENANT_A, null, SaleStatus.RECORDED, PaymentMethod.CASH,
				List.of(SaleLine.priced(RICE, "Arroz", BigDecimal.ONE, 125)), 125, "cashier-2", "corr-2", null, NOW);
		store.concurrentWinner = new IdempotencyRecord(winner.id(), RecordSaleUseCase.requestHash(request));
		store.concurrentSale = winner;

		SaleResult result = record(TENANT_A, "k1", request);
		assertTrue(result.replayed());
		assertEquals(winner.id(), result.sale().id());
		assertTrue(store.outbox.isEmpty());
	}

	@Test
	void anUnavailableCatalogRecordsNothing() {
		catalog.unavailable = true;
		assertThrows(CatalogUnavailableException.class, () -> record(TENANT_A, "k1", sale(line(RICE, "1", 125))));
		assertTrue(store.idempotency.isEmpty());
	}

	@Test
	void saleRecordedFollowsTheCatalogEnvelope() {
		UUID store1 = UUID.randomUUID();
		Sale recorded = useCase.record(TENANT_A, "cashier-1", "corr-7", "token", "k1",
				new NewSale(store1, PaymentMethod.CASH, null, List.of(line(TOMATO, "0.5", 250)))).sale();

		Map<String, Object> envelope = store.outbox.get(0);
		assertEquals("SaleRecorded.v1", envelope.get("eventType"));
		assertEquals(1, envelope.get("schemaVersion"));
		assertEquals(TENANT_A.toString(), envelope.get("tenantId"));
		assertEquals("Sale", envelope.get("aggregateType"));
		assertEquals(recorded.id().toString(), envelope.get("aggregateId"));
		assertEquals("corr-7", envelope.get("correlationId"));
		assertNull(envelope.get("causationId"));
		assertEquals("pos-sales", envelope.get("producer"));
		Map<?, ?> payload = (Map<?, ?>) envelope.get("payload");
		assertEquals(store1.toString(), payload.get("storeId"));
		assertEquals(125L, payload.get("totalCents"));
		Map<?, ?> eventLine = (Map<?, ?>) ((List<?>) payload.get("lines")).get(0);
		assertEquals("0.500", eventLine.get("quantity"));
		assertEquals(125L, eventLine.get("lineTotalCents"));
	}

	@Test
	void requestHashIgnoresScaleButNotContent() {
		assertEquals(RecordSaleUseCase.requestHash(sale(line(RICE, "2.5", 125))),
				RecordSaleUseCase.requestHash(sale(line(RICE, "2.500", 125))));
		assertNotEquals(RecordSaleUseCase.requestHash(sale(line(RICE, "2.5", 125))),
				RecordSaleUseCase.requestHash(sale(line(RICE, "2.5", 126))));
	}

	@Test
	void salesPageNewestFirst() {
		for (int index = 0; index < 5; index++) {
			Sale sale = new Sale(com.vengaveci.sales.domain.SaleIds.next(NOW.plusMillis(index)), TENANT_A, null,
					SaleStatus.RECORDED, PaymentMethod.CASH, List.of(SaleLine.priced(RICE, "Arroz", BigDecimal.ONE, 125)),
					125, "u", "c", null, NOW.plusMillis(index));
			store.sales.put(sale.id(), sale);
		}
		SalePage first = query.list(TENANT_A, null, 2);
		assertEquals(NOW.plusMillis(4), first.sales().get(0).occurredAt());
		SalePage second = query.list(TENANT_A, UUID.fromString(first.nextCursor()), 2);
		SalePage last = query.list(TENANT_A, UUID.fromString(second.nextCursor()), 2);
		assertEquals(1, last.sales().size());
		assertNull(last.nextCursor());
		assertTrue(query.list(TENANT_B, null, 10).sales().isEmpty());
	}

	private static final class FakeCatalog implements CatalogPrices {

		final Map<UUID, CatalogProduct> products = new HashMap<>();
		final List<String> tokens = new ArrayList<>();
		int calls;
		boolean unavailable;

		@Override
		public Map<UUID, CatalogProduct> find(String bearerToken, Collection<UUID> productIds) {
			calls++;
			tokens.add(bearerToken);
			if (unavailable) {
				throw new CatalogUnavailableException();
			}
			Map<UUID, CatalogProduct> found = new HashMap<>();
			productIds.forEach(id -> {
				if (products.containsKey(id)) {
					found.put(id, products.get(id));
				}
			});
			return found;
		}
	}
}
