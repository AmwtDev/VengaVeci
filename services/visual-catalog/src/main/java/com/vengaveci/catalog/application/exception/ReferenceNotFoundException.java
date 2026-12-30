package com.vengaveci.catalog.application.exception;

/** A request names a category or template that does not exist. */
public class ReferenceNotFoundException extends RuntimeException {

	private final String field;

	public ReferenceNotFoundException(String field) {
		this.field = field;
	}

	public String field() {
		return field;
	}
}
