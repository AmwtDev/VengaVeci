package com.vengaveci.assistant.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;

/**
 * BR-02, the same rule Promotion Rules applies: the cost is the quantity times the lot's unit cost, rounded half
 * up; the minimum margin is a share of the cost, rounded up and never under one cent; the suggested price is the
 * minimum rounded up to the next 5 cents. The AI Assistant uses it as a guardrail, never as the final word: the
 * owner approves the price in Promotion Rules (BR-03).
 */
public final class RescuePricing {

	private static final long CASH_STEP_CENTS = 5;

	private final BigDecimal marginRate;

	public RescuePricing(BigDecimal marginRate) {
		if (marginRate == null || marginRate.signum() < 0 || marginRate.compareTo(BigDecimal.ONE) > 0) {
			throw new IllegalArgumentException("The minimum margin rate must be between 0 and 1.");
		}
		this.marginRate = marginRate;
	}

	public Limits limits(BigDecimal quantity, long unitCostCents) {
		if (quantity == null || quantity.signum() <= 0 || unitCostCents < 0) {
			throw new IllegalArgumentException("Quantity must be positive and unit cost not negative.");
		}
		long costCents = quantity.multiply(BigDecimal.valueOf(unitCostCents))
				.setScale(0, RoundingMode.HALF_UP).longValueExact();
		long marginCents = Math.max(1, BigDecimal.valueOf(costCents).multiply(marginRate)
				.setScale(0, RoundingMode.CEILING).longValueExact());
		long minimumPriceCents = costCents + marginCents;
		long suggestedPriceCents = ((minimumPriceCents + CASH_STEP_CENTS - 1) / CASH_STEP_CENTS) * CASH_STEP_CENTS;
		return new Limits(costCents, minimumPriceCents, suggestedPriceCents);
	}

	public record Limits(long costCents, long minimumPriceCents, long suggestedPriceCents) {
	}
}
