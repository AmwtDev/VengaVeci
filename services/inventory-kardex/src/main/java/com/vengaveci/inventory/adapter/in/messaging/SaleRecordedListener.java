package com.vengaveci.inventory.adapter.in.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.inventory.application.usecase.ApplySaleUseCase;
import com.vengaveci.inventory.application.usecase.SaleRecordedEvent;

/**
 * Consumes SaleRecorded.v1 from POS Sales (AM-55). The offset is committed only after the transaction that
 * applied the sale commits; a redelivered event is recognized by its eventId and changes nothing.
 */
@Component
class SaleRecordedListener {

	private static final Logger LOG = LoggerFactory.getLogger(SaleRecordedListener.class);

	private final ApplySaleUseCase applySale;
	private final SaleRecordedParser parser;

	SaleRecordedListener(ApplySaleUseCase applySale, ObjectMapper objectMapper) {
		this.applySale = applySale;
		this.parser = new SaleRecordedParser(objectMapper);
	}

	@KafkaListener(
			id = "inventory-sale-recorded",
			topics = "${inventory.events.sale-recorded-topic:sale.recorded.v1}",
			groupId = "${inventory.events.group-id:inventory-kardex}",
			autoStartup = "${inventory.events.enabled:true}")
	void onSaleRecorded(String value) {
		SaleRecordedEvent event = parser.parse(value);
		if (applySale.apply(event)) {
			LOG.info("Applied sale {} from event {}.", event.saleId(), event.eventId());
		} else {
			LOG.info("Event {} was already applied.", event.eventId());
		}
	}
}
