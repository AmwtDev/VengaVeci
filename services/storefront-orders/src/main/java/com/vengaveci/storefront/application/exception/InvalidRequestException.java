package com.vengaveci.storefront.application.exception;

import java.util.List;

/** A request that bean validation cannot judge alone; the fields go into the error details. */
public class InvalidRequestException extends RuntimeException {

	private final List<String> fields;

	public InvalidRequestException(List<String> fields) {
		this.fields = List.copyOf(fields);
	}

	public List<String> fields() {
		return fields;
	}
}
