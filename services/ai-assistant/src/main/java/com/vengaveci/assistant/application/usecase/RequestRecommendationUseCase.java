package com.vengaveci.assistant.application.usecase;

import com.vengaveci.assistant.application.port.out.GenerationQueue;
import com.vengaveci.assistant.application.port.out.RecommendationStore;
import com.vengaveci.assistant.domain.RiskSignal;

/**
 * Turns a risk event into a background job, so a slow model never holds the Kafka consumer. A signal that already
 * has a recommendation is not queued again; one queued twice is still generated once.
 */
public class RequestRecommendationUseCase {

	private final RecommendationStore store;
	private final GenerationQueue queue;

	public RequestRecommendationUseCase(RecommendationStore store, GenerationQueue queue) {
		this.store = store;
		this.queue = queue;
	}

	/** Returns false when the signal was already handled. */
	public boolean request(RiskSignal signal) {
		if (store.findBySignal(signal.eventId()).isPresent()) {
			return false;
		}
		queue.enqueue(signal);
		return true;
	}
}
