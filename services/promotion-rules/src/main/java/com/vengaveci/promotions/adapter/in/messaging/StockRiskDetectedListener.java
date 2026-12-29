package com.vengaveci.promotions.adapter.in.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.promotions.application.usecase.ProposeRescueUseCase;
import com.vengaveci.promotions.application.usecase.StockRiskSignal;

/**
 * Consumes StockRiskDetected.v1 from Inventory (Flow B). The offset is committed only after the proposal is
 * stored; a redelivered event finds the lot's promotion and changes nothing.
 */
@Component
class StockRiskDetectedListener {

	private static final Logger LOG = LoggerFactory.getLogger(StockRiskDetectedListener.class);

	private final ProposeRescueUseCase proposeRescue;
	private final StockRiskDetectedParser parser;

	StockRiskDetectedListener(ProposeRescueUseCase proposeRescue, ObjectMapper objectMapper) {
		this.proposeRescue = proposeRescue;
		this.parser = new StockRiskDetectedParser(objectMapper);
	}

	@KafkaListener(
			id = "promotions-stock-risk-detected",
			topics = "${promotions.events.stock-risk-topic:stock.risk-detected.v1}",
			groupId = "${promotions.events.group-id:promotion-rules}",
			autoStartup = "${promotions.events.enabled:true}")
	void onStockRiskDetected(String value) {
		StockRiskSignal signal = parser.parse(value);
		ProposeRescueUseCase.Outcome outcome = proposeRescue.propose(signal);
		LOG.info("Lot {} from event {}: {}.", signal.lotId(), signal.eventId(), outcome);
	}
}
