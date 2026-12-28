package com.vengaveci.waste.application.exception;

public class EvidenceLimitReachedException extends RuntimeException {

	public EvidenceLimitReachedException() {
		super("The waste record already has the most evidence photographs allowed.");
	}
}
