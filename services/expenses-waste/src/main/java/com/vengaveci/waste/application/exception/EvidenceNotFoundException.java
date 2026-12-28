package com.vengaveci.waste.application.exception;

public class EvidenceNotFoundException extends RuntimeException {

	public EvidenceNotFoundException() {
		super("The evidence was not found.");
	}
}
