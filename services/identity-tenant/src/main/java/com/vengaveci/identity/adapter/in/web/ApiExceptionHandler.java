package com.vengaveci.identity.adapter.in.web;

import java.time.Instant;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.vengaveci.identity.application.exception.InvalidTenantNameException;
import com.vengaveci.identity.application.exception.TenantNameAlreadyExistsException;

import jakarta.servlet.http.HttpServletRequest;

@RestControllerAdvice
public class ApiExceptionHandler {

	@ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
	ResponseEntity<ApiErrorResponse> validationError(
			Exception exception,
			HttpServletRequest request) {
		List<String> details = exception instanceof MethodArgumentNotValidException validationException
				? validationException.getBindingResult().getFieldErrors().stream()
						.map(fieldError -> fieldError.getField())
						.distinct()
						.sorted()
						.toList()
				: List.of();
		return error(
				request,
				HttpStatus.BAD_REQUEST,
				"VALIDATION_ERROR",
				"The request does not match its schema.",
				details);
	}

	@ExceptionHandler(InvalidTenantNameException.class)
	ResponseEntity<ApiErrorResponse> invalidTenantName(HttpServletRequest request) {
		return error(
				request,
				HttpStatus.BAD_REQUEST,
				"VALIDATION_ERROR",
				"The request does not match its schema.",
				List.of("name"));
	}

	@ExceptionHandler(TenantNameAlreadyExistsException.class)
	ResponseEntity<ApiErrorResponse> tenantNameAlreadyExists(HttpServletRequest request) {
		return error(
				request,
				HttpStatus.CONFLICT,
				"TENANT_NAME_ALREADY_EXISTS",
				"A tenant with this name already exists.",
				List.of());
	}

	private static ResponseEntity<ApiErrorResponse> error(
			HttpServletRequest request,
			HttpStatus status,
			String code,
			String message,
			List<String> details) {
		return ResponseEntity.status(status).body(new ApiErrorResponse(
				code,
				message,
				details,
				ApiErrorResponseWriter.correlationId(request),
				Instant.now()));
	}
}
