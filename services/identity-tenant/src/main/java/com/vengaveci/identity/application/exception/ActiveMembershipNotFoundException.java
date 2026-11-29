package com.vengaveci.identity.application.exception;

public class ActiveMembershipNotFoundException extends RuntimeException {

	public ActiveMembershipNotFoundException() {
		super("No active membership is available for this identity.");
	}
}
