package com.vengaveci.inventory.adapter.in.messaging;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.inventory.application.usecase.ApplyWasteUseCase;
import com.vengaveci.inventory.application.usecase.WasteRecordedEvent;

/**
 * Consumes WasteRecorded.v1 from Expenses and Waste (AM-67). The offset is committed only after the transaction
 * that applied the waste commits; a redelivered event is recognized by its eventId and changes nothing.
 */
@Component
class WasteRecordedListener {

	private static final Logger LOG = LoggerFactory.getLogger(WasteRecordedListener.class);

	private final ApplyWasteUseCase applyWaste;
	private final WasteRecordedParser parser;

	WasteRecordedListener(ApplyWasteUseCase applyWaste, ObjectMapper objectMapper) {
		this.applyWaste = applyWaste;
		this.parser = new WasteRecordedParser(objectMapper);
	}

	@KafkaListener(
			id = "inventory-waste-recorded",
			topics = "${inventory.events.waste-recorded-topic:waste.recorded.v1}",
			groupId = "${inventory.events.group-id:inventory-kardex}",
			autoStartup = "${inventory.events.enabled:true}")
	void onWasteRecorded(String value) {
		WasteRecordedEvent event = parser.parse(value);
		if (applyWaste.apply(event)) {
			LOG.info("Applied waste record {} from event {}.", event.wasteId(), event.eventId());
		} else {
			LOG.info("Event {} was already applied.", event.eventId());
		}
	}
}
