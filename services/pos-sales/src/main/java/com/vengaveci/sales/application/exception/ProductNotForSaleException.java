package com.vengaveci.sales.application.exception;

import java.util.List;

public class ProductNotForSaleException extends FieldsException {

	public ProductNotForSaleException(List<String> fields) {
		super(fields);
	}
}
