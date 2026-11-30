package com.vengaveci.stores.domain;

public class InvalidStoreDataException extends RuntimeException {

	public InvalidStoreDataException(String message) {
		super(message);
	}
}
