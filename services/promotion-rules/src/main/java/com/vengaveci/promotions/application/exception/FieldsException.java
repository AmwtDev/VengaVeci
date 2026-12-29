package com.vengaveci.promotions.application.exception;

import java.util.List;

/** A rejection that names request fields; the fields go into the error details. */
public abstract class FieldsException extends RuntimeException {

	private final List<String> fields;

	protected FieldsException(List<String> fields) {
		this.fields = List.copyOf(fields);
	}

	public List<String> fields() {
		return fields;
	}
}
