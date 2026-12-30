package com.vengaveci.assistant.application.port.out;

import com.vengaveci.assistant.domain.RiskSignal;

/** The {@code recommendation.generate} work queue on RabbitMQ (S6-05). */
public interface GenerationQueue {

	void enqueue(RiskSignal signal);
}
