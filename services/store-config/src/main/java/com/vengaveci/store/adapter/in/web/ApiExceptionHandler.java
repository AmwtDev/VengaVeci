package com.vengaveci.store.adapter.in.web;

import java.time.Instant;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.vengaveci.store.application.exception.StoreNotFoundException;
import com.vengaveci.store.domain.InvalidStateTransitionException;
import com.vengaveci.store.domain.StoreNotReadyException;

import jakarta.servlet.http.HttpServletRequest;

@RestControllerAdvice
public class ApiExceptionHandler {

	@ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
	ResponseEntity<ApiErrorResponse> validationError(Exception exception, HttpServletRequest request) {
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

	@ExceptionHandler(AccessDeniedException.class)
	ResponseEntity<ApiErrorResponse> forbidden(HttpServletRequest request) {
		return error(
				request,
				HttpStatus.FORBIDDEN,
				"FORBIDDEN",
				"The caller's role or tenant does not allow the operation.",
				List.of());
	}

	@ExceptionHandler({StoreNotFoundException.class, MethodArgumentTypeMismatchException.class})
	ResponseEntity<ApiErrorResponse> notFound(HttpServletRequest request) {
		return error(request, HttpStatus.NOT_FOUND, "NOT_FOUND", "The resource was not found.", List.of());
	}

	@ExceptionHandler(InvalidStateTransitionException.class)
	ResponseEntity<ApiErrorResponse> invalidStateTransition(HttpServletRequest request) {
		return error(
				request,
				HttpStatus.CONFLICT,
				"INVALID_STATE_TRANSITION",
				"The store cannot move to the requested state.",
				List.of());
	}

	@ExceptionHandler(StoreNotReadyException.class)
	ResponseEntity<ApiErrorResponse> storeNotReady(HttpServletRequest request) {
		return error(
				request,
				HttpStatus.UNPROCESSABLE_ENTITY,
				"STORE_NOT_READY",
				"The store needs a commercialName and city before activation.",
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
