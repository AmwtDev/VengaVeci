package com.vengaveci.catalog.application.exception;

import java.util.List;

/** A request that bean validation cannot judge alone, such as fields required only without a template. */
public class InvalidRequestException extends RuntimeException {

	private final List<String> fields;

	public InvalidRequestException(List<String> fields) {
		this.fields = List.copyOf(fields);
	}

	public List<String> fields() {
		return fields;
	}
}
