package com.vengaveci.stores.application.exception;

public class StoreAlreadyExistsException extends RuntimeException {

	public StoreAlreadyExistsException() {
		super("An owner can have only one store.");
	}

	public StoreAlreadyExistsException(Throwable cause) {
		super("An owner can have only one store.", cause);
	}
}
