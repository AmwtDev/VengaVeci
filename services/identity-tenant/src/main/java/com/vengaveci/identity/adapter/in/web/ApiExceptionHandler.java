package com.vengaveci.identity.adapter.in.web;

import java.time.Instant;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.vengaveci.identity.application.exception.ActiveMembershipNotFoundException;
import com.vengaveci.identity.application.exception.OwnerProvisioningException;
import com.vengaveci.identity.application.exception.TenantNotFoundException;

@RestControllerAdvice
public class ApiExceptionHandler {

	@ExceptionHandler(TenantNotFoundException.class)
	ResponseEntity<ApiError> tenantNotFound() {
		return error(HttpStatus.NOT_FOUND, "TENANT_NOT_FOUND", "Tenant was not found.");
	}

	@ExceptionHandler(ActiveMembershipNotFoundException.class)
	ResponseEntity<ApiError> membershipNotFound() {
		return error(HttpStatus.FORBIDDEN, "MEMBERSHIP_NOT_FOUND", "No active membership is available.");
	}

	@ExceptionHandler(OwnerProvisioningException.class)
	ResponseEntity<ApiError> ownerProvisioningFailed() {
		return error(HttpStatus.BAD_GATEWAY, "OWNER_PROVISIONING_FAILED",
				"Owner provisioning could not be completed.");
	}

	private static ResponseEntity<ApiError> error(HttpStatus status, String code, String message) {
		return ResponseEntity.status(status).body(new ApiError(code, message, Instant.now()));
	}

	public record ApiError(String code, String message, Instant timestamp) {
	}
}
