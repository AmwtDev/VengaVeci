package com.vengaveci.identity.application.exception;

public class OwnerProvisioningException extends RuntimeException {

	public OwnerProvisioningException() {
		super("The owner invitation could not be completed.");
	}

	public OwnerProvisioningException(Throwable cause) {
		super("The owner invitation could not be completed.", cause);
	}
}
