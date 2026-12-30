package com.vengaveci.assistant.adapter.out.messaging;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.assistant.application.exception.InvalidEventException;
import com.vengaveci.assistant.domain.RiskSignal;

/** The body of a {@code recommendation.generate} job: the risk signal, as JSON. */
public final class RiskSignalCodec {

	private final ObjectMapper objectMapper;

	public RiskSignalCodec(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	public byte[] encode(RiskSignal signal) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("eventId", signal.eventId().toString());
		body.put("tenantId", signal.tenantId().toString());
		body.put("lotId", signal.lotId().toString());
		body.put("productId", signal.productId().toString());
		body.put("expiresOn", signal.expiresOn().toString());
		body.put("daysToExpiry", signal.daysToExpiry());
		body.put("quantityAtRisk", signal.quantityAtRisk().toPlainString());
		body.put("averageDailySales", signal.averageDailySales().toPlainString());
		body.put("unitCostCents", signal.unitCostCents());
		body.put("correlationId", signal.correlationId());
		try {
			return objectMapper.writeValueAsBytes(body);
		} catch (Exception exception) {
			throw new IllegalStateException("The job cannot be written.", exception);
		}
	}

	public RiskSignal decode(byte[] body) {
		try {
			JsonNode node = objectMapper.readTree(body);
			return new RiskSignal(
					UUID.fromString(node.get("eventId").asText()),
					UUID.fromString(node.get("tenantId").asText()),
					UUID.fromString(node.get("lotId").asText()),
					UUID.fromString(node.get("productId").asText()),
					LocalDate.parse(node.get("expiresOn").asText()),
					node.get("daysToExpiry").asInt(),
					new BigDecimal(node.get("quantityAtRisk").asText()),
					new BigDecimal(node.get("averageDailySales").asText()),
					node.get("unitCostCents").asLong(),
					node.path("correlationId").asText(""));
		} catch (Exception exception) {
			throw new InvalidEventException("The job body is not a valid risk signal.", exception);
		}
	}
}
