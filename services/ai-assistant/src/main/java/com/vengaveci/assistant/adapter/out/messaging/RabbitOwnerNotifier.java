package com.vengaveci.assistant.adapter.out.messaging;

import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.assistant.application.port.out.OwnerNotifier;
import com.vengaveci.assistant.domain.Recommendation;

/**
 * Tells n8n that a recommendation waits for the owner. The message names the tenant and the recommendation and
 * carries the basket's title and price; n8n looks up whom to notify itself, so no contact data travels here.
 */
@Component
class RabbitOwnerNotifier implements OwnerNotifier {

	static final String TYPE = "RECOMMENDATION_READY";

	private final RabbitTemplate rabbit;
	private final ObjectMapper objectMapper;
	private final String queue;

	RabbitOwnerNotifier(RabbitTemplate rabbit, ObjectMapper objectMapper,
			@Value("${assistant.queues.notify}") String queue) {
		this.rabbit = rabbit;
		this.objectMapper = objectMapper;
		this.queue = queue;
	}

	@Override
	public void recommendationReady(Recommendation recommendation) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("type", TYPE);
		body.put("tenantId", recommendation.tenantId().toString());
		body.put("recommendationId", recommendation.id().toString());
		body.put("title", recommendation.proposal().title());
		body.put("suggestedPriceCents", recommendation.proposal().suggestedPriceCents());
		body.put("validUntil", recommendation.validUntil().toString());
		body.put("source", recommendation.source().name());
		try {
			Message message = MessageBuilder.withBody(objectMapper.writeValueAsBytes(body))
					.setContentType(MessageProperties.CONTENT_TYPE_JSON)
					.setMessageId(recommendation.id().toString())
					.setDeliveryMode(MessageDeliveryMode.PERSISTENT)
					.build();
			rabbit.send(RabbitTopology.COMMANDS_EXCHANGE, queue, message);
		} catch (JsonProcessingException exception) {
			throw new IllegalStateException("The notification cannot be written.", exception);
		}
	}
}
