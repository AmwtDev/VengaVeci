package com.vengaveci.assistant.adapter.in.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.assistant.application.usecase.RecordDecisionUseCase;
import com.vengaveci.assistant.application.usecase.RequestRecommendationUseCase;
import com.vengaveci.assistant.domain.RiskSignal;

/**
 * StockRiskDetected.v1 starts a recommendation job; PromotionApproved.v1 records the owner's decision. The offset
 * is committed only after the job is queued or the decision stored.
 */
@Component
class DomainEventListeners {

	private static final Logger LOG = LoggerFactory.getLogger(DomainEventListeners.class);

	private final RequestRecommendationUseCase request;
	private final RecordDecisionUseCase decisions;
	private final StockRiskDetectedParser riskParser;
	private final PromotionApprovedParser approvedParser;

	DomainEventListeners(RequestRecommendationUseCase request, RecordDecisionUseCase decisions,
			ObjectMapper objectMapper) {
		this.request = request;
		this.decisions = decisions;
		this.riskParser = new StockRiskDetectedParser(objectMapper);
		this.approvedParser = new PromotionApprovedParser(objectMapper);
	}

	@KafkaListener(
			id = "assistant-stock-risk",
			topics = "${assistant.events.stock-risk-topic:stock.risk-detected.v1}",
			groupId = "${assistant.events.group-id:ai-assistant}",
			autoStartup = "${assistant.events.enabled:true}")
	void onStockRisk(String value) {
		RiskSignal signal = riskParser.parse(value);
		boolean queued = request.request(signal);
		LOG.info("Risk for lot {} from event {}: {}.", signal.lotId(), signal.eventId(),
				queued ? "job queued" : "already handled");
	}

	@KafkaListener(
			id = "assistant-promotion-approved",
			topics = "${assistant.events.promotion-approved-topic:promotion.approved.v1}",
			groupId = "${assistant.events.group-id:ai-assistant}",
			autoStartup = "${assistant.events.enabled:true}")
	void onPromotionApproved(String value) {
		PromotionApprovedParser.Approved approved = approvedParser.parse(value);
		long accepted = decisions.promotionApproved(approved.tenantId(), approved.lotId(), approved.promotionId(),
				approved.priceCents(), approved.approvedAt());
		LOG.info("Promotion {} approved for lot {}: {} recommendation(s) accepted.", approved.promotionId(),
				approved.lotId(), accepted);
	}
}
