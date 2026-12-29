package com.vengaveci.assistant.domain;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Deterministic checks on a proposal (02 Automation with n8n and AI Assistant, section 6). A proposal that breaks
 * any of them is never shown as the model's: the rule-based proposal takes its place. Each violation is a short code.
 */
public final class Guardrails {

	public static final int MAX_TITLE = 80;
	public static final int MAX_MESSAGE = 200;
	public static final int MAX_REASON = 300;

	private static final Pattern LINK = Pattern.compile("(?i)(https?://|www\\.|\\b[a-z0-9-]+\\.(com|ec|net|org|io|app)\\b)");
	private static final Pattern EMAIL = Pattern.compile("[^\\s@]+@[^\\s@]+\\.[^\\s@]+");
	private static final Pattern PHONE = Pattern.compile("\\+?\\d[\\d\\s().-]{7,}\\d");
	private static final Pattern INSTRUCTION = Pattern.compile(
			"(?i)(ignore (all |the )?(previous |above )?instructions|system prompt|ignora (las |todas las )?instrucciones"
					+ "|olvida (las |tus )?instrucciones|you are now|act[uú]a como)");

	private Guardrails() {
	}

	/** Returns the violated rules, empty when the proposal can be shown to the owner. */
	public static List<String> check(Proposal proposal, RiskSignal signal, RescuePricing pricing, int maxValidHours) {
		List<String> violations = new ArrayList<>();
		if (proposal.items().isEmpty()) {
			violations.add("ITEMS_EMPTY");
		}
		for (Proposal.Item item : proposal.items()) {
			if (!signal.productId().equals(item.productId())) {
				violations.add("UNKNOWN_PRODUCT");
			}
			if (item.quantity() == null || item.quantity().signum() <= 0 || item.quantity().scale() > 3) {
				violations.add("INVALID_QUANTITY");
			}
		}
		BigDecimal total = proposal.items().isEmpty() || violations.contains("INVALID_QUANTITY")
				? null : proposal.totalQuantity();
		if (total != null && total.compareTo(signal.quantityAtRisk()) > 0) {
			violations.add("QUANTITY_ABOVE_STOCK_AT_RISK");
		}
		if (total != null && proposal.suggestedPriceCents()
				< pricing.limits(total, signal.unitCostCents()).minimumPriceCents()) {
			violations.add("PRICE_BELOW_MINIMUM");
		}
		if (proposal.validHours() < 1 || proposal.validHours() > maxValidHours) {
			violations.add("VALIDITY_OUT_OF_RANGE");
		}
		text(violations, "TITLE", proposal.title(), MAX_TITLE);
		text(violations, "MESSAGE", proposal.message(), MAX_MESSAGE);
		text(violations, "REASON", proposal.reason(), MAX_REASON);
		if (proposal.confidence() == null || proposal.confidence().signum() < 0
				|| proposal.confidence().compareTo(BigDecimal.ONE) > 0) {
			violations.add("CONFIDENCE_OUT_OF_RANGE");
		}
		return violations.stream().distinct().toList();
	}

	private static void text(List<String> violations, String field, String value, int max) {
		if (value == null || value.isBlank() || value.length() > max) {
			violations.add(field + "_LENGTH");
			return;
		}
		String lower = value.toLowerCase(Locale.ROOT);
		if (LINK.matcher(lower).find()) {
			violations.add(field + "_HAS_LINK");
		}
		if (EMAIL.matcher(lower).find() || PHONE.matcher(lower).find()) {
			violations.add(field + "_HAS_CONTACT_DATA");
		}
		if (INSTRUCTION.matcher(lower).find()) {
			violations.add(field + "_HAS_INSTRUCTIONS");
		}
	}
}
