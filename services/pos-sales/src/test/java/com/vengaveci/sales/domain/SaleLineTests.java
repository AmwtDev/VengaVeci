package com.vengaveci.sales.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class SaleLineTests {

	private static final UUID PRODUCT = UUID.randomUUID();

	@Test
	void lineTotalIsQuantityTimesCatalogPriceRoundedHalfUp() {
		assertEquals(250, SaleLine.priced(PRODUCT, "Arroz", new BigDecimal("2"), 125).lineTotalCents());
		assertEquals(83, SaleLine.priced(PRODUCT, "Tomate", new BigDecimal("0.333"), 250).lineTotalCents());
		assertEquals(1, SaleLine.priced(PRODUCT, "Tomate", new BigDecimal("0.002"), 250).lineTotalCents());
		assertEquals(0, SaleLine.priced(PRODUCT, "Muestra", new BigDecimal("1"), 0).lineTotalCents());
		assertEquals(new BigDecimal("2.500"), SaleLine.priced(PRODUCT, "Queso", new BigDecimal("2.5"), 100).quantity());
	}

	@Test
	void quantityMustBePositiveWithinTheLimitAndAtMostThreeDecimals() {
		for (String quantity : List.of("0", "-1", "10000.001", "1.0001")) {
			assertThrows(IllegalArgumentException.class,
					() -> SaleLine.priced(PRODUCT, "Arroz", new BigDecimal(quantity), 125), quantity);
		}
	}

	@Test
	void saleTotalMustBeTheSumOfItsLines() {
		SaleLine line = SaleLine.priced(PRODUCT, "Arroz", BigDecimal.ONE, 125);
		Instant now = Instant.now();
		assertThrows(IllegalArgumentException.class, () -> new Sale(UUID.randomUUID(), UUID.randomUUID(), null,
				SaleStatus.RECORDED, PaymentMethod.CASH, List.of(line), 124, "u", "c", null, now));
		assertThrows(IllegalArgumentException.class, () -> new Sale(UUID.randomUUID(), UUID.randomUUID(), null,
				SaleStatus.RECORDED, PaymentMethod.CASH, List.of(), 0, "u", "c", null, now));
	}

	@Test
	void saleIdsAreVersion7AndSortByTimeAsText() {
		UUID earlier = SaleIds.next(Instant.parse("2026-12-28T15:00:00.000Z"));
		UUID later = SaleIds.next(Instant.parse("2026-12-28T15:00:00.001Z"));
		assertEquals(7, earlier.version());
		assertEquals(2, earlier.variant());
		assertTrue(earlier.toString().compareTo(later.toString()) < 0);
	}
}
