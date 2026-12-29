package com.vengaveci.assistant.adapter.out.model;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.assistant.application.port.out.ModelInput;
import com.vengaveci.assistant.application.port.out.RecommendationModel;

/**
 * The deterministic fallback (S6-04): a basket of the whole quantity at risk at the suggested price of BR-02, valid
 * for as long as the lot allows, with a plain explanation. It answers in the same JSON as any model, so it goes
 * through the same parser and guardrails.
 */
public class RuleBasedModel implements RecommendationModel {

	public static final String ID = "rules";
	public static final String VERSION = "1";
	private static final int DEFAULT_VALID_HOURS = 24;

	private final ObjectMapper objectMapper;

	public RuleBasedModel(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	@Override
	public String id() {
		return ID;
	}

	@Override
	public String version() {
		return VERSION;
	}

	@Override
	public String propose(ModelInput input) {
		Map<String, Object> item = new LinkedHashMap<>();
		item.put("productId", input.productId().toString());
		item.put("quantity", input.quantityAtRisk().toPlainString());
		Map<String, Object> proposal = new LinkedHashMap<>();
		proposal.put("title", "Canasta de rescate");
		proposal.put("items", List.of(item));
		proposal.put("suggestedPriceCents", input.suggestedPriceCents());
		proposal.put("validHours", Math.min(DEFAULT_VALID_HOURS, input.maxValidHours()));
		proposal.put("message", "Precio especial para retirar hoy en la tienda.");
		proposal.put("reason", reason(input));
		proposal.put("confidence", new BigDecimal("0.60"));
		try {
			return objectMapper.writeValueAsString(proposal);
		} catch (JsonProcessingException exception) {
			throw new IllegalStateException("The rule-based proposal cannot be written.", exception);
		}
	}

	private static String reason(ModelInput input) {
		String days = input.daysToExpiry() <= 0 ? "vence hoy"
				: input.daysToExpiry() == 1 ? "vence en 1 día" : "vence en " + input.daysToExpiry() + " días";
		return "El lote " + days + " y al ritmo de venta actual quedarían " + input.quantityAtRisk().toPlainString()
				+ " unidades sin vender. El precio cubre el costo y el margen mínimo.";
	}
}
