package com.vengaveci.promotions.application.exception;

import java.util.List;

public class InvalidRequestException extends FieldsException {

	public InvalidRequestException(List<String> fields) {
		super(fields);
	}
}
