package com.vengaveci.promotions.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * BR-02: a rescue price may not go below cost plus the minimum margin, unless the owner authorizes a clearance
 * with a documented reason. Cost is the quantity at risk times the lot's unit cost, rounded half up. The minimum
 * margin is a share of that cost, rounded up, and never less than one cent. The suggested price is the minimum
 * rounded up to the next 5 cents, which is easier to charge in cash.
 */
public final class RescuePricing {

	public static final BigDecimal DEFAULT_MARGIN_RATE = new BigDecimal("0.10");
	private static final long CASH_STEP_CENTS = 5;

	private final BigDecimal marginRate;

	public RescuePricing(BigDecimal marginRate) {
		if (marginRate == null || marginRate.signum() < 0 || marginRate.compareTo(BigDecimal.ONE) > 0) {
			throw new IllegalArgumentException("The minimum margin rate must be between 0 and 1.");
		}
		this.marginRate = marginRate;
	}

	public Prices price(BigDecimal quantity, long unitCostCents) {
		if (quantity == null || quantity.signum() <= 0 || unitCostCents < 0) {
			throw new IllegalArgumentException("Quantity must be positive and unit cost not negative.");
		}
		long costCents = quantity.multiply(BigDecimal.valueOf(unitCostCents))
				.setScale(0, RoundingMode.HALF_UP).longValueExact();
		long marginCents = Math.max(1, BigDecimal.valueOf(costCents).multiply(marginRate)
				.setScale(0, RoundingMode.CEILING).longValueExact());
		long minimumPriceCents = costCents + marginCents;
		long suggestedPriceCents = ((minimumPriceCents + CASH_STEP_CENTS - 1) / CASH_STEP_CENTS) * CASH_STEP_CENTS;
		return new Prices(costCents, marginCents, minimumPriceCents, suggestedPriceCents);
	}

	public record Prices(long costCents, long minimumMarginCents, long minimumPriceCents, long suggestedPriceCents) {
	}
}
