package com.vengaveci.assistant.application.exception;

/** A model answer that does not match the proposal schema. */
public class InvalidProposalException extends RuntimeException {

	public InvalidProposalException(String message) {
		super(message);
	}

	public InvalidProposalException(String message, Throwable cause) {
		super(message, cause);
	}
}
