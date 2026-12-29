package com.vengaveci.storefront.application.exception;

/** No such order for the caller: another customer's or another tenant's order reads the same way. */
public class OrderNotFoundException extends RuntimeException {

	public OrderNotFoundException() {
		super("The order was not found.");
	}
}
