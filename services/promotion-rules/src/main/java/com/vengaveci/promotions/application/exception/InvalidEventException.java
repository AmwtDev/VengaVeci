package com.vengaveci.promotions.application.exception;

/** An event that cannot be read; retrying cannot fix it, so it goes straight to the dead-letter topic. */
public class InvalidEventException extends RuntimeException {

	public InvalidEventException(String message) {
		super(message);
	}

	public InvalidEventException(String message, Throwable cause) {
		super(message, cause);
	}
}
