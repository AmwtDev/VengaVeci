package com.vengaveci.waste.domain;

import java.math.BigDecimal;

/** Waste quantities: exact decimals with at most three places, above zero and at most 1,000,000. */
public final class Quantities {

	public static final BigDecimal MAX = new BigDecimal("1000000");
	public static final int MAX_SCALE = 3;

	private Quantities() {
	}

	public static boolean valid(BigDecimal quantity) {
		return quantity != null
				&& quantity.signum() > 0
				&& quantity.compareTo(MAX) <= 0
				&& quantity.stripTrailingZeros().scale() <= MAX_SCALE;
	}

	public static BigDecimal normalize(BigDecimal quantity) {
		return quantity.setScale(MAX_SCALE);
	}
}
