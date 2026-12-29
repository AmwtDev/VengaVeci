package com.vengaveci.analytics.adapter.in.messaging;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.analytics.application.usecase.IngestEventUseCase;
import com.vengaveci.analytics.domain.ReceivedEvent;

/**
 * Consumes every domain topic into the audit trail (Sprint 4, S4-04). The offset is committed only after the event
 * is archived and stored; a redelivered event changes nothing.
 */
@Component
class DomainEventListener {

	private static final Logger LOG = LoggerFactory.getLogger(DomainEventListener.class);

	private final IngestEventUseCase ingest;
	private final DomainEventParser parser;

	DomainEventListener(IngestEventUseCase ingest, ObjectMapper objectMapper) {
		this.ingest = ingest;
		this.parser = new DomainEventParser(objectMapper);
	}

	@KafkaListener(
			id = "analytics-domain-events",
			topics = "#{'${analytics.events.topics}'.split(',')}",
			groupId = "${analytics.events.group-id:analytics-audit}",
			autoStartup = "${analytics.events.enabled:true}")
	void onEvent(ConsumerRecord<String, String> record) {
		ReceivedEvent event = parser.parse(record.value());
		boolean appended = ingest.ingest(event);
		LOG.info("{} {} from {}: {}.", event.eventType(), event.eventId(), record.topic(),
				appended ? "recorded" : "already recorded");
	}
}
