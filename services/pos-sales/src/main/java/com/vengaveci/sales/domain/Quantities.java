package com.vengaveci.sales.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Sold quantities are exact decimals with up to three places: units, kilograms, or liters. */
public final class Quantities {

	public static final int SCALE = 3;
	public static final BigDecimal MAX_LINE_QUANTITY = new BigDecimal("10000");

	private Quantities() {
	}

	/** Returns the quantity at scale 3, or throws when it is not positive, too large, or too precise. */
	public static BigDecimal lineQuantity(BigDecimal quantity) {
		if (quantity == null || quantity.signum() <= 0 || quantity.compareTo(MAX_LINE_QUANTITY) > 0) {
			throw new IllegalArgumentException("quantity is out of range.");
		}
		try {
			return quantity.setScale(SCALE, RoundingMode.UNNECESSARY);
		} catch (ArithmeticException tooPrecise) {
			throw new IllegalArgumentException("quantity has more than three decimal places.", tooPrecise);
		}
	}

	/** Line total in cents, rounded half up: 0.333 kg at 250 cents is 83 cents. */
	public static long lineTotalCents(BigDecimal quantity, long unitPriceCents) {
		return quantity.multiply(BigDecimal.valueOf(unitPriceCents))
				.setScale(0, RoundingMode.HALF_UP)
				.longValueExact();
	}
}
