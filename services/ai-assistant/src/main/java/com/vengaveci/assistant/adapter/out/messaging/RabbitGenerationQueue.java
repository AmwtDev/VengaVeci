package com.vengaveci.assistant.adapter.out.messaging;

import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageBuilder;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.vengaveci.assistant.application.port.out.GenerationQueue;
import com.vengaveci.assistant.domain.RiskSignal;

@Component
class RabbitGenerationQueue implements GenerationQueue {

	private final RabbitTemplate rabbit;
	private final RiskSignalCodec codec;
	private final String queue;

	RabbitGenerationQueue(RabbitTemplate rabbit, ObjectMapper objectMapper,
			@Value("${assistant.queues.generate}") String queue) {
		this.rabbit = rabbit;
		this.codec = new RiskSignalCodec(objectMapper);
		this.queue = queue;
	}

	@Override
	public void enqueue(RiskSignal signal) {
		Message message = MessageBuilder.withBody(codec.encode(signal))
				.setContentType(MessageProperties.CONTENT_TYPE_JSON)
				.setMessageId(signal.eventId().toString())
				.setCorrelationId(signal.correlationId())
				.setDeliveryMode(MessageDeliveryMode.PERSISTENT)
				.build();
		rabbit.send(RabbitTopology.COMMANDS_EXCHANGE, queue, message);
	}
}
