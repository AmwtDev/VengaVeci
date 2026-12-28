package com.vengaveci.inventory.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class ReceiptLineTests {

	private static ReceiptLine line(String quantity, long unitCostCents) {
		return new ReceiptLine(UUID.randomUUID(), new BigDecimal(quantity), unitCostCents, null);
	}

	@Test
	void quantityIsKeptAtThreeDecimalPlaces() {
		assertEquals(new BigDecimal("2.500"), line("2.5", 100).quantity());
		assertEquals(new BigDecimal("12.000"), line("12", 100).quantity());
		assertEquals(new BigDecimal("0.001"), line("0.001", 0).quantity());
		assertEquals(new BigDecimal("1000000.000"), line("1000000", 0).quantity());
	}

	@Test
	void quantityMustBePositiveWithinTheLimitAndAtMostThreeDecimals() {
		assertThrows(IllegalArgumentException.class, () -> line("0", 100));
		assertThrows(IllegalArgumentException.class, () -> line("-1", 100));
		assertThrows(IllegalArgumentException.class, () -> line("1000000.001", 100));
		assertThrows(IllegalArgumentException.class, () -> line("1.0005", 100));
	}

	@Test
	void unitCostIsIntegerCentsWithinTheLimit() {
		assertThrows(IllegalArgumentException.class, () -> line("1", -1));
		assertThrows(IllegalArgumentException.class, () -> line("1", ReceiptLine.MAX_UNIT_COST_CENTS + 1));
		assertThrows(IllegalArgumentException.class,
				() -> new ReceiptLine(null, BigDecimal.ONE, 1, null));
	}
}
