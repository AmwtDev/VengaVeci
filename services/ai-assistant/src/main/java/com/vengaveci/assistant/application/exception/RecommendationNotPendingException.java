package com.vengaveci.assistant.application.exception;

public class RecommendationNotPendingException extends RuntimeException {

	public RecommendationNotPendingException() {
		super("The recommendation is no longer waiting for review.");
	}
}
