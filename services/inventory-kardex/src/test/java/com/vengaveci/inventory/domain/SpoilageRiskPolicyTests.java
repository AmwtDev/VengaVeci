package com.vengaveci.inventory.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.vengaveci.inventory.domain.SpoilageRiskPolicy.Lot;
import com.vengaveci.inventory.domain.SpoilageRiskPolicy.ProductStock;

class SpoilageRiskPolicyTests {

	private static final LocalDate TODAY = LocalDate.parse("2026-12-29");
	private static final UUID TENANT = UUID.randomUUID();
	private static final UUID PRODUCT = UUID.randomUUID();
	private final SpoilageRiskPolicy policy = new SpoilageRiskPolicy(3, 14);

	private static Lot lot(String quantity, LocalDate expiresOn, String receivedAt) {
		return new Lot(UUID.randomUUID(), new BigDecimal(quantity), 80, expiresOn, Instant.parse(receivedAt));
	}

	private static ProductStock stock(String onHand, String sold, Lot... lots) {
		return new ProductStock(TENANT, PRODUCT, new BigDecimal(onHand), new BigDecimal(sold), List.of(lots));
	}

	@Test
	void theStockThatWillNotSellBeforeExpiryIsAtRisk() {
		Lot milk = lot("10", TODAY.plusDays(1), "2026-12-20T10:00:00Z");
		// 14 sold in 14 days: one a day; two days left (today and tomorrow) sell 2 of the 10.
		List<StockRisk> risks = policy.evaluate(stock("10", "14", milk), TODAY);
		assertEquals(1, risks.size());
		StockRisk risk = risks.get(0);
		assertEquals(milk.lotId(), risk.lotId());
		assertEquals(2, risk.daysToExpiry());
		assertEquals(new BigDecimal("10.000"), risk.quantityInLot());
		assertEquals(new BigDecimal("8.000"), risk.quantityAtRisk());
		assertEquals(new BigDecimal("1.000"), risk.averageDailySales());
		assertEquals(80, risk.unitCostCents());
	}

	@Test
	void theBalanceSitsInTheLastExpiringLotsFirst() {
		Lot soon = lot("10", TODAY.plusDays(2), "2026-12-20T10:00:00Z");
		Lot later = lot("6", TODAY.plusDays(30), "2026-12-25T10:00:00Z");
		// 9 on hand: the later lot holds 6, the soon lot only 3 of its 10. No sales.
		List<StockRisk> risks = policy.evaluate(stock("9", "0", soon, later), TODAY);
		assertEquals(1, risks.size());
		assertEquals(soon.lotId(), risks.get(0).lotId());
		assertEquals(new BigDecimal("3.000"), risks.get(0).quantityAtRisk());
	}

	@Test
	void expectedSalesEmptyTheEarliestLotFirst() {
		Lot first = lot("4", TODAY, "2026-12-20T10:00:00Z");
		Lot second = lot("6", TODAY.plusDays(2), "2026-12-21T10:00:00Z");
		// Two a day: today sells 2 of the first lot (2 at risk); by its expiry in 3 days, 6 sell in all,
		// 4 of them from the first lot, so 2 of the second's 6 sell and 4 are at risk.
		List<StockRisk> risks = policy.evaluate(stock("10", "28", first, second), TODAY);
		assertEquals(2, risks.size());
		assertEquals(new BigDecimal("2.000"), risks.get(0).quantityAtRisk());
		assertEquals(new BigDecimal("4.000"), risks.get(1).quantityAtRisk());
	}

	@Test
	void fastSellersFarExpiriesExpiredLotsAndEmptyShelvesAreNotRisks() {
		assertTrue(policy.evaluate(stock("5", "140", lot("5", TODAY.plusDays(1), "2026-12-20T10:00:00Z")), TODAY).isEmpty());
		assertTrue(policy.evaluate(stock("5", "0", lot("5", TODAY.plusDays(4), "2026-12-20T10:00:00Z")), TODAY).isEmpty());
		assertTrue(policy.evaluate(stock("5", "0", lot("5", TODAY.minusDays(1), "2026-12-20T10:00:00Z")), TODAY).isEmpty());
		assertTrue(policy.evaluate(stock("0", "0", lot("5", TODAY.plusDays(1), "2026-12-20T10:00:00Z")), TODAY).isEmpty());
		assertTrue(policy.evaluate(stock("-3", "0", lot("5", TODAY.plusDays(1), "2026-12-20T10:00:00Z")), TODAY).isEmpty());
		// A lot without an expiry date holds the stock first and is never at risk.
		assertTrue(policy.evaluate(stock("5", "0", lot("5", TODAY.plusDays(1), "2026-12-20T10:00:00Z"),
				lot("5", null, "2026-12-21T10:00:00Z")), TODAY).isEmpty());
	}

	@Test
	void decimalsAreRoundedDownToTheGram() {
		List<StockRisk> risks = policy.evaluate(stock("2.5", "1", lot("2.5", TODAY.plusDays(1), "2026-12-20T10:00:00Z")), TODAY);
		// 1 / 14 = 0.071 a day, 0.142 in two days: 2.358 at risk.
		assertEquals(new BigDecimal("0.071"), risks.get(0).averageDailySales());
		assertEquals(new BigDecimal("2.358"), risks.get(0).quantityAtRisk());
	}

	@Test
	void rejectsAnImpossibleConfiguration() {
		assertThrows(IllegalArgumentException.class, () -> new SpoilageRiskPolicy(-1, 14));
		assertThrows(IllegalArgumentException.class, () -> new SpoilageRiskPolicy(3, 0));
	}
}
