package com.vengaveci.storefront.adapter.in.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.storefront.application.usecase.StorefrontUseCase;

/**
 * Builds the storefront projection from PromotionPublished.v1 (S7-02). The offset is committed only after the
 * promotion and its event id are stored; a redelivered event changes nothing.
 */
@Component
class PromotionPublishedListener {

	private static final Logger LOG = LoggerFactory.getLogger(PromotionPublishedListener.class);

	private final StorefrontUseCase storefront;
	private final PromotionPublishedParser parser;

	PromotionPublishedListener(StorefrontUseCase storefront, ObjectMapper objectMapper) {
		this.storefront = storefront;
		this.parser = new PromotionPublishedParser(objectMapper);
	}

	@KafkaListener(
			id = "storefront-promotion-published",
			topics = "${storefront.events.promotion-published-topic:promotion.published.v1}",
			groupId = "${storefront.events.group-id:storefront-orders}",
			autoStartup = "${storefront.events.enabled:true}")
	void onPromotionPublished(String value) {
		PromotionPublishedParser.Parsed parsed = parser.parse(value);
		boolean applied = storefront.project(parsed.eventId(), PromotionPublishedParser.EVENT_TYPE, parsed.promotion());
		LOG.info("Promotion {} from event {}: {}.", parsed.promotion().promotionId(), parsed.eventId(),
				applied ? "projected" : "already applied");
	}
}
