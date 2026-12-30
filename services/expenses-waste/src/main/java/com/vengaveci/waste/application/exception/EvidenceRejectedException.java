package com.vengaveci.waste.application.exception;

public class EvidenceRejectedException extends RuntimeException {

	public EvidenceRejectedException() {
		super("The uploaded file is not an allowed image or is too large; it was removed.");
	}
}
