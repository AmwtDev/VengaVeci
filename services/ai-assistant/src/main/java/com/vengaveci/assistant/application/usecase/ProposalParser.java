package com.vengaveci.assistant.application.usecase;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.assistant.application.exception.InvalidProposalException;
import com.vengaveci.assistant.domain.Proposal;

/**
 * Parses a model answer against the proposal schema in {@code prompts/rescue-basket-proposal.schema.json} (S6-03):
 * exactly the known fields, with the right types. Unknown fields, missing fields, non-numeric prices or quantities
 * written as anything but decimal strings are rejected. Business limits are the guardrails' job.
 */
public final class ProposalParser {

	static final Set<String> FIELDS = Set.of(
			"title", "items", "suggestedPriceCents", "validHours", "message", "reason", "confidence");
	private static final Set<String> ITEM_FIELDS = Set.of("productId", "quantity");
	private static final int MAX_ITEMS = 5;

	private final ObjectMapper objectMapper;

	public ProposalParser(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	public Proposal parse(String answer) {
		JsonNode root;
		try {
			root = answer == null ? null : objectMapper.readTree(answer);
		} catch (JsonProcessingException exception) {
			throw new InvalidProposalException("The answer is not JSON.", exception);
		}
		if (root == null || !root.isObject()) {
			throw new InvalidProposalException("The answer is not a JSON object.");
		}
		exactFields(root, FIELDS, "proposal");
		JsonNode items = root.get("items");
		if (!items.isArray() || items.isEmpty() || items.size() > MAX_ITEMS) {
			throw new InvalidProposalException("items must hold 1 to " + MAX_ITEMS + " entries.");
		}
		List<Proposal.Item> parsedItems = new ArrayList<>();
		for (JsonNode item : items) {
			if (!item.isObject()) {
				throw new InvalidProposalException("An item is not an object.");
			}
			exactFields(item, ITEM_FIELDS, "item");
			parsedItems.add(new Proposal.Item(uuid(item.get("productId")), decimal(item.get("quantity"))));
		}
		return new Proposal(
				text(root.get("title"), "title"),
				parsedItems,
				wholeNumber(root.get("suggestedPriceCents"), "suggestedPriceCents"),
				Math.toIntExact(wholeNumber(root.get("validHours"), "validHours")),
				text(root.get("message"), "message"),
				text(root.get("reason"), "reason"),
				confidence(root.get("confidence")));
	}

	private static void exactFields(JsonNode node, Set<String> expected, String what) {
		Set<String> present = new java.util.HashSet<>();
		for (Iterator<String> names = node.fieldNames(); names.hasNext();) {
			present.add(names.next());
		}
		if (!present.equals(expected)) {
			throw new InvalidProposalException("The " + what + " fields do not match the schema.");
		}
	}

	private static String text(JsonNode node, String field) {
		if (!node.isTextual()) {
			throw new InvalidProposalException(field + " is not text.");
		}
		return node.asText();
	}

	private static long wholeNumber(JsonNode node, String field) {
		if (!node.isIntegralNumber() || !node.canConvertToInt()) {
			throw new InvalidProposalException(field + " is not a whole number.");
		}
		return node.asLong();
	}

	private static BigDecimal confidence(JsonNode node) {
		if (!node.isNumber()) {
			throw new InvalidProposalException("confidence is not a number.");
		}
		return node.decimalValue();
	}

	private static UUID uuid(JsonNode node) {
		if (!node.isTextual()) {
			throw new InvalidProposalException("productId is not text.");
		}
		try {
			return UUID.fromString(node.asText());
		} catch (IllegalArgumentException exception) {
			throw new InvalidProposalException("productId is not a UUID.", exception);
		}
	}

	private static BigDecimal decimal(JsonNode node) {
		if (!node.isTextual() || !node.asText().matches("^[0-9]{1,7}(\\.[0-9]{1,3})?$")) {
			throw new InvalidProposalException("quantity is not a decimal string with up to three places.");
		}
		return new BigDecimal(node.asText());
	}
}
