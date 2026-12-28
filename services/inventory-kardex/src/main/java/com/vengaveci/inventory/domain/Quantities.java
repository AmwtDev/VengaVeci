package com.vengaveci.inventory.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/** Stock quantities are exact decimals with up to three places: units, kilograms, or liters. */
public final class Quantities {

	public static final int SCALE = 3;
	public static final BigDecimal MAX_RECEIPT_QUANTITY = new BigDecimal("1000000");

	private Quantities() {
	}

	/** Returns the quantity at scale 3, or throws when it is not positive, too large, or too precise. */
	public static BigDecimal receiptQuantity(BigDecimal quantity) {
		if (quantity == null || quantity.signum() <= 0 || quantity.compareTo(MAX_RECEIPT_QUANTITY) > 0) {
			throw new IllegalArgumentException("quantity is out of range.");
		}
		try {
			return quantity.setScale(SCALE, RoundingMode.UNNECESSARY);
		} catch (ArithmeticException tooPrecise) {
			throw new IllegalArgumentException("quantity has more than three decimal places.", tooPrecise);
		}
	}

	public static BigDecimal normalize(BigDecimal value) {
		return value.setScale(SCALE, RoundingMode.UNNECESSARY);
	}
}
