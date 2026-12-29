package com.vengaveci.promotions.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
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

import com.vengaveci.promotions.application.exception.ConcurrentChangeException;
import com.vengaveci.promotions.application.exception.PromotionNotFoundException;
import com.vengaveci.promotions.application.usecase.ProposeRescueUseCase.Outcome;
import com.vengaveci.promotions.domain.Promotion;
import com.vengaveci.promotions.domain.PromotionStatus;
import com.vengaveci.promotions.domain.RescuePricing;

class PromotionUseCasesTests {

	// 10:00 in Guayaquil on Dec 29.
	private static final Instant NOW = Instant.parse("2026-12-29T15:00:00Z");
	private static final UUID TENANT_A = UUID.randomUUID();
	private static final UUID TENANT_B = UUID.randomUUID();
	private static final UUID STORE = UUID.randomUUID();

	private final InMemoryPromotions repository = new InMemoryPromotions();
	private final Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
	private final ProposeRescueUseCase propose =
			new ProposeRescueUseCase(repository, new RescuePricing(new BigDecimal("0.10")), clock);
	private final PromotionDecisionUseCase decisions = new PromotionDecisionUseCase(repository, clock);
	private final PromotionQueryUseCase query = new PromotionQueryUseCase(repository, clock);

	private static StockRiskSignal signal(UUID tenant, UUID lot, String expiresOn) {
		return new StockRiskSignal(UUID.randomUUID(), tenant, lot, UUID.randomUUID(), LocalDate.parse(expiresOn),
				new BigDecimal("7.714"), 90, "corr-1");
	}

	@Test
	void aSignalBecomesOneProposalPerLotValidUntilTheEndOfTheExpiryDayInGuayaquil() {
		UUID lot = UUID.randomUUID();
		assertEquals(Outcome.PROPOSED, propose.propose(signal(TENANT_A, lot, "2026-12-30")));
		assertEquals(Outcome.ALREADY_PROPOSED, propose.propose(signal(TENANT_A, lot, "2026-12-30")));
		assertEquals(Outcome.ALREADY_EXPIRED, propose.propose(signal(TENANT_A, UUID.randomUUID(), "2026-12-28")));

		Promotion promotion = query.list(TENANT_A, null).get(0);
		assertEquals(PromotionStatus.PROPOSED, promotion.status());
		assertEquals(Instant.parse("2026-12-31T05:00:00Z"), promotion.validUntil());
		assertEquals(764, promotion.minimumPriceCents());
		assertEquals(765, promotion.suggestedPriceCents());
		assertEquals(1, query.list(TENANT_A, null).size());
		assertTrue(repository.outbox.isEmpty(), "A proposal publishes nothing (BR-03).");
	}

	@Test
	void approvalAndPublicationWriteTheirEventsWithTheCatalogPayload() {
		propose.propose(signal(TENANT_A, UUID.randomUUID(), "2026-12-30"));
		UUID id = query.list(TENANT_A, PromotionStatus.PROPOSED).get(0).id();

		decisions.approve(TENANT_A, id, new PromotionDecisionUseCase.Approval(STORE, 800L, "Leche de rescate", null),
				"owner-a", "corr-2");
		Promotion published = decisions.publish(TENANT_A, id, "owner-a", "corr-3");
		assertEquals(PromotionStatus.PUBLISHED, published.status());

		assertEquals(2, repository.outbox.size());
		Map<String, Object> approved = repository.outbox.get(0);
		assertEquals("PromotionApproved.v1", approved.get("eventType"));
		assertEquals(TENANT_A.toString(), approved.get("tenantId"));
		assertEquals("Promotion", approved.get("aggregateType"));
		assertEquals("corr-2", approved.get("correlationId"));
		Map<?, ?> payload = (Map<?, ?>) repository.outbox.get(1).get("payload");
		assertEquals("PromotionPublished.v1", repository.outbox.get(1).get("eventType"));
		assertEquals(STORE.toString(), payload.get("storeId"));
		assertEquals("Leche de rescate", payload.get("title"));
		assertEquals(800L, payload.get("priceCents"));
		assertEquals(70L, payload.get("minimumMarginCents"));
		assertEquals(true, payload.get("pickupOnly"));
		assertEquals("7.714", ((Map<?, ?>) ((List<?>) payload.get("items")).get(0)).get("quantity"));
	}

	@Test
	void rejectionEmitsNothingAndAnotherTenantCannotSeeOrDecide() {
		propose.propose(signal(TENANT_A, UUID.randomUUID(), "2026-12-30"));
		UUID id = query.list(TENANT_A, null).get(0).id();

		assertTrue(query.list(TENANT_B, null).isEmpty());
		assertThrows(PromotionNotFoundException.class, () -> query.get(TENANT_B, id));
		assertThrows(PromotionNotFoundException.class, () -> decisions.publish(TENANT_B, id, "owner-b", "c"));
		assertThrows(PromotionNotFoundException.class, () -> decisions.approve(TENANT_B, id,
				new PromotionDecisionUseCase.Approval(STORE, null, null, null), "owner-b", "c"));

		decisions.reject(TENANT_A, id, "Ya lo vendí", "owner-a");
		assertEquals(PromotionStatus.REJECTED, query.get(TENANT_A, id).status());
		assertTrue(repository.outbox.isEmpty());
		assertEquals(1, query.list(TENANT_A, PromotionStatus.REJECTED).size());
		assertTrue(query.list(TENANT_A, PromotionStatus.PROPOSED).isEmpty());
	}

	@Test
	void aConcurrentChangeIsReported() {
		propose.propose(signal(TENANT_A, UUID.randomUUID(), "2026-12-30"));
		UUID id = query.list(TENANT_A, null).get(0).id();
		repository.failNextDecision = true;
		assertThrows(ConcurrentChangeException.class, () -> decisions.reject(TENANT_A, id, "no", "owner-a"));
		assertEquals(PromotionStatus.PROPOSED, query.get(TENANT_A, id).status());
	}
}
