package com.vengaveci.waste.application.exception;

/** The waste record does not exist in the caller's tenant; another tenant's record looks the same. */
public class WasteNotFoundException extends RuntimeException {

	public WasteNotFoundException() {
		super("The waste record was not found.");
	}
}
