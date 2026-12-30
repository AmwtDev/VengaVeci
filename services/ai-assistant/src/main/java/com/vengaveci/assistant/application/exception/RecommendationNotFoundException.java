package com.vengaveci.assistant.application.exception;

public class RecommendationNotFoundException extends RuntimeException {

	public RecommendationNotFoundException() {
		super("The recommendation was not found.");
	}
}
