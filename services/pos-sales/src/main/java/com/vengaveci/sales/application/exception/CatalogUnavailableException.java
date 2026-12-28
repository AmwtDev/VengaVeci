package com.vengaveci.sales.application.exception;

/** The catalog could not be read. */
public class CatalogUnavailableException extends RuntimeException {

	public CatalogUnavailableException() {
		super("The catalog could not be read.");
	}

	public CatalogUnavailableException(Throwable cause) {
		super("The catalog could not be read.", cause);
	}
}
