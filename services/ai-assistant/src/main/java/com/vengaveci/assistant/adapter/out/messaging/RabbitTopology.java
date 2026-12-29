package com.vengaveci.assistant.adapter.out.messaging;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * The RabbitMQ commands of Sprint 6 (ADR-003): {@code recommendation.generate} for the worker and
 * {@code owner.notify} for n8n. Both are durable and dead-letter to {@code <queue>.dlq} through
 * {@code vengaveci.dlx}, which the {@code dead-letter-review} workflow watches.
 */
@Configuration
public class RabbitTopology {

	public static final String COMMANDS_EXCHANGE = "vengaveci.commands";
	public static final String DEAD_LETTER_EXCHANGE = "vengaveci.dlx";

	@Bean
	DirectExchange commandsExchange() {
		return new DirectExchange(COMMANDS_EXCHANGE, true, false);
	}

	@Bean
	DirectExchange deadLetterExchange() {
		return new DirectExchange(DEAD_LETTER_EXCHANGE, true, false);
	}

	@Bean
	Queue generateQueue(@Value("${assistant.queues.generate}") String name) {
		return withDeadLetter(name);
	}

	@Bean
	Queue generateDeadLetterQueue(@Value("${assistant.queues.generate}") String name) {
		return QueueBuilder.durable(name + ".dlq").build();
	}

	@Bean
	Queue notifyQueue(@Value("${assistant.queues.notify}") String name) {
		return withDeadLetter(name);
	}

	@Bean
	Queue notifyDeadLetterQueue(@Value("${assistant.queues.notify}") String name) {
		return QueueBuilder.durable(name + ".dlq").build();
	}

	@Bean
	Binding generateBinding(Queue generateQueue, DirectExchange commandsExchange) {
		return BindingBuilder.bind(generateQueue).to(commandsExchange).with(generateQueue.getName());
	}

	@Bean
	Binding notifyBinding(Queue notifyQueue, DirectExchange commandsExchange) {
		return BindingBuilder.bind(notifyQueue).to(commandsExchange).with(notifyQueue.getName());
	}

	@Bean
	Binding generateDeadLetterBinding(Queue generateDeadLetterQueue, DirectExchange deadLetterExchange) {
		return BindingBuilder.bind(generateDeadLetterQueue).to(deadLetterExchange)
				.with(generateDeadLetterQueue.getName());
	}

	@Bean
	Binding notifyDeadLetterBinding(Queue notifyDeadLetterQueue, DirectExchange deadLetterExchange) {
		return BindingBuilder.bind(notifyDeadLetterQueue).to(deadLetterExchange)
				.with(notifyDeadLetterQueue.getName());
	}

	private static Queue withDeadLetter(String name) {
		return QueueBuilder.durable(name)
				.deadLetterExchange(DEAD_LETTER_EXCHANGE)
				.deadLetterRoutingKey(name + ".dlq")
				.build();
	}
}
