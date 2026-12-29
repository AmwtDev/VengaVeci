package com.vengaveci.promotions.application.exception;

/** The promotion changed between the read and the write; the caller reloads it and decides again. */
public class ConcurrentChangeException extends RuntimeException {

	public ConcurrentChangeException() {
		super("The promotion was changed by another request.");
	}
}
