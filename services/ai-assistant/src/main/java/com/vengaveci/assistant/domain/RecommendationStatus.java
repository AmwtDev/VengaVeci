package com.vengaveci.assistant.domain;

/**
 * PENDING_REVIEW waits for the owner. ACCEPTED means the owner approved the lot's promotion in Promotion Rules.
 * DISMISSED means the owner set it aside. EXPIRED is a pending recommendation whose validity ended; it is never
 * stored, only read.
 */
public enum RecommendationStatus {
	PENDING_REVIEW,
	ACCEPTED,
	DISMISSED,
	EXPIRED
}
