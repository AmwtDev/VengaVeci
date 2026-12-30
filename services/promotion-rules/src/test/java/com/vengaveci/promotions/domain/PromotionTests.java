package com.vengaveci.promotions.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.vengaveci.promotions.domain.PromotionRuleException.Reason;

class PromotionTests {

	private static final Instant PROPOSED_AT = Instant.parse("2026-12-29T15:00:00Z");
	private static final Instant VALID_UNTIL = Instant.parse("2026-12-31T05:00:00Z");
	private static final UUID STORE = UUID.randomUUID();

	static Promotion proposed() {
		return Promotion.propose(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
				UUID.randomUUID(), LocalDate.parse("2026-12-30"), new BigDecimal("4.000"), 100,
				new RescuePricing(new BigDecimal("0.10")).price(new BigDecimal("4.000"), 100), PROPOSED_AT,
				VALID_UNTIL);
	}

	@Test
	void approvalUsesTheSuggestedPriceAndPublicationFollows() {
		Promotion approved = proposed().approve(STORE, null, "  ", null, "owner-1", PROPOSED_AT.plusSeconds(60));
		assertEquals(PromotionStatus.APPROVED, approved.status());
		assertEquals(440L, approved.priceCents());
		assertEquals(Promotion.DEFAULT_TITLE, approved.title());
		assertEquals(2, approved.version());

		Promotion published = approved.publish("owner-1", PROPOSED_AT.plusSeconds(120));
		assertEquals(PromotionStatus.PUBLISHED, published.status());
		assertEquals(STORE, published.storeId());
		assertEquals(3, published.version());
	}

	@Test
	void belowTheMinimumNeedsAClearanceReason() {
		PromotionRuleException refused = assertThrows(PromotionRuleException.class,
				() -> proposed().approve(STORE, 439L, null, null, "owner-1", PROPOSED_AT));
		assertEquals(Reason.BELOW_MINIMUM_PRICE, refused.reason());

		Promotion clearance = proposed().approve(STORE, 300L, "Liquidación", " Vence mañana ", "owner-1", PROPOSED_AT);
		assertEquals(300L, clearance.priceCents());
		assertEquals("Vence mañana", clearance.clearanceReason());
		assertEquals("Liquidación", clearance.title());

		// A reason given with a price that meets the minimum is not a clearance.
		assertNull(proposed().approve(STORE, 500L, null, "por si acaso", "owner-1", PROPOSED_AT).clearanceReason());
	}

	@Test
	void onlyProposedPromotionsAreApprovedOrRejectedAndOnlyApprovedOnesPublished() {
		Promotion rejected = proposed().reject(" No vale la pena ", "owner-1", PROPOSED_AT);
		assertEquals(PromotionStatus.REJECTED, rejected.status());
		assertEquals("No vale la pena", rejected.rejectionReason());

		assertEquals(Reason.INVALID_STATE, assertThrows(PromotionRuleException.class,
				() -> rejected.approve(STORE, null, null, null, "owner-1", PROPOSED_AT)).reason());
		assertEquals(Reason.INVALID_STATE, assertThrows(PromotionRuleException.class,
				() -> proposed().publish("owner-1", PROPOSED_AT)).reason());
		Promotion approved = proposed().approve(STORE, null, null, null, "owner-1", PROPOSED_AT);
		assertEquals(Reason.INVALID_STATE, assertThrows(PromotionRuleException.class,
				() -> approved.reject("tarde", "owner-1", PROPOSED_AT)).reason());
	}

	@Test
	void anOpenPromotionExpiresWhenItsValidityEnds() {
		Promotion promotion = proposed();
		assertEquals(PromotionStatus.PROPOSED, promotion.statusAt(VALID_UNTIL.minusMillis(1)));
		assertEquals(PromotionStatus.EXPIRED, promotion.statusAt(VALID_UNTIL));
		assertEquals(Reason.EXPIRED, assertThrows(PromotionRuleException.class,
				() -> promotion.approve(STORE, null, null, null, "owner-1", VALID_UNTIL)).reason());

		Promotion approved = promotion.approve(STORE, null, null, null, "owner-1", PROPOSED_AT);
		assertEquals(Reason.EXPIRED, assertThrows(PromotionRuleException.class,
				() -> approved.publish("owner-1", VALID_UNTIL.plusSeconds(1))).reason());

		Promotion published = approved.publish("owner-1", PROPOSED_AT);
		assertEquals(PromotionStatus.PUBLISHED, published.statusAt(VALID_UNTIL.plusSeconds(1)));
	}
}
