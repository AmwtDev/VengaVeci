package com.vengaveci.assistant.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * The structured output of a model (02 Automation with n8n and AI Assistant, section 5): a rescue basket the owner
 * can review. It is only a proposal; guardrails check it and the owner decides.
 */
public record Proposal(
		String title,
		List<Item> items,
		long suggestedPriceCents,
		int validHours,
		String message,
		String reason,
		BigDecimal confidence) {

	public Proposal {
		items = List.copyOf(items);
	}

	public record Item(UUID productId, BigDecimal quantity) {
	}

	public BigDecimal totalQuantity() {
		return items.stream().map(Item::quantity).reduce(BigDecimal.ZERO, BigDecimal::add);
	}
}
