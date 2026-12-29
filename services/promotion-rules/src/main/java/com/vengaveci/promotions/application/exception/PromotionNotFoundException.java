package com.vengaveci.promotions.application.exception;

/** No promotion with that id exists in the caller's tenant; another tenant's promotion reads the same way. */
public class PromotionNotFoundException extends RuntimeException {

	public PromotionNotFoundException() {
		super("The promotion was not found.");
	}
}
