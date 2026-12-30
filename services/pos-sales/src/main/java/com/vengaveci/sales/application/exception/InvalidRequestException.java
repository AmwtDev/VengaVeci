package com.vengaveci.sales.application.exception;

import java.util.List;

public class InvalidRequestException extends FieldsException {

	public InvalidRequestException(List<String> fields) {
		super(fields);
	}
}
