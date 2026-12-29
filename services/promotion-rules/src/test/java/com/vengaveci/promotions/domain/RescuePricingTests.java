package com.vengaveci.promotions.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.math.BigDecimal;

import org.junit.jupiter.api.Test;

class RescuePricingTests {

	private final RescuePricing pricing = new RescuePricing(new BigDecimal("0.10"));

	@Test
	void minimumIsCostPlusMarginAndTheSuggestionRoundsUpToFiveCents() {
		// 7.714 liters at 90 cents cost 694.26, so 694 cents; 10% margin rounded up is 70.
		RescuePricing.Prices prices = pricing.price(new BigDecimal("7.714"), 90);
		assertEquals(694, prices.costCents());
		assertEquals(70, prices.minimumMarginCents());
		assertEquals(764, prices.minimumPriceCents());
		assertEquals(765, prices.suggestedPriceCents());
	}

	@Test
	void aSuggestionAlreadyOnFiveCentsStaysAndTheMarginIsAtLeastOneCent() {
		RescuePricing.Prices exact = pricing.price(new BigDecimal("4.000"), 100);
		assertEquals(440, exact.minimumPriceCents());
		assertEquals(440, exact.suggestedPriceCents());

		RescuePricing.Prices free = pricing.price(new BigDecimal("2.000"), 0);
		assertEquals(0, free.costCents());
		assertEquals(1, free.minimumMarginCents());
		assertEquals(5, free.suggestedPriceCents());
	}

	@Test
	void invalidInputsAreRefused() {
		assertThrows(IllegalArgumentException.class, () -> new RescuePricing(new BigDecimal("-0.01")));
		assertThrows(IllegalArgumentException.class, () -> new RescuePricing(new BigDecimal("1.01")));
		assertThrows(IllegalArgumentException.class, () -> pricing.price(BigDecimal.ZERO, 10));
		assertThrows(IllegalArgumentException.class, () -> pricing.price(BigDecimal.ONE, -1));
	}
}
