package com.vengaveci.sales.application.exception;

import java.util.List;

public class PriceMismatchException extends FieldsException {

	public PriceMismatchException(List<String> fields) {
		super(fields);
	}
}
