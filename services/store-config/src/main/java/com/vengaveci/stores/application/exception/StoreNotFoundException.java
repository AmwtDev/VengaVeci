package com.vengaveci.stores.application.exception;

public class StoreNotFoundException extends RuntimeException {

	public StoreNotFoundException() {
		super("Store was not found.");
	}
}
