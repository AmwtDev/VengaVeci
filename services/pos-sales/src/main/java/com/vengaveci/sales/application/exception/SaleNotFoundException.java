package com.vengaveci.sales.application.exception;

/** The sale does not exist in the caller's tenant. */
public class SaleNotFoundException extends RuntimeException {

	public SaleNotFoundException() {
		super("The sale does not exist in the caller's tenant.");
	}

	public SaleNotFoundException(Throwable cause) {
		super("The sale does not exist in the caller's tenant.", cause);
	}
}
