package com.vengaveci.waste.application.exception;

public class EvidenceNotUploadedException extends RuntimeException {

	public EvidenceNotUploadedException() {
		super("The photograph has not been uploaded yet.");
	}
}
