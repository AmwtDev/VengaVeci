package com.vengaveci.store.application.exception;

import org.springframework.security.access.AccessDeniedException;

public class StoreAccessDeniedException extends AccessDeniedException {

	public StoreAccessDeniedException() {
		super("The caller's role or tenant does not allow the operation.");
	}
}
