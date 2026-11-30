package com.vengaveci.stores.domain;

public class InvalidStoreStateException extends RuntimeException {

	public InvalidStoreStateException(String message) {
		super(message);
	}
}
