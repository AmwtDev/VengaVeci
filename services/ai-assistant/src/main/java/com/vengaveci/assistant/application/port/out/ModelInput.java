package com.vengaveci.assistant.application.port.out;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * The only data a model receives (02 Automation with n8n and AI Assistant, section 4). No tenant id, token, store
 * address, person or other tenant's data. Prices come from deterministic rules.
 */
public record ModelInput(
		UUID productId,
		BigDecimal quantityAtRisk,
		long unitCostCents,
		long costCents,
		long minimumPriceCents,
		long suggestedPriceCents,
		int daysToExpiry,
		BigDecimal averageDailySales,
		int maxValidHours) {
}
