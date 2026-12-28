package com.vengaveci.sales.application.exception;

/** A key was already used with a different request. */
public class IdempotencyKeyReusedException extends RuntimeException {

	public IdempotencyKeyReusedException() {
		super("A key was already used with a different request.");
	}

	public IdempotencyKeyReusedException(Throwable cause) {
		super("A key was already used with a different request.", cause);
	}
}
