package com.vengaveci.assistant.application.port.out;

import com.vengaveci.assistant.domain.Recommendation;

/** The {@code owner.notify} queue that n8n reads (S6-05, S6-07). It carries no personal data. */
public interface OwnerNotifier {

	void recommendationReady(Recommendation recommendation);
}
