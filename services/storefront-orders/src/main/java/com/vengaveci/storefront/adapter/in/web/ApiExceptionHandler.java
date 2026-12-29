package com.vengaveci.storefront.adapter.in.web;

import java.time.Instant;
import java.util.List;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.HandlerMethodValidationException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;


import com.vengaveci.storefront.application.exception.IdempotencyKeyReusedException;
import com.vengaveci.storefront.application.exception.InvalidRequestException;
import com.vengaveci.storefront.application.exception.OrderNotFoundException;
import com.vengaveci.storefront.domain.OrderRuleException;

import jakarta.servlet.http.HttpServletRequest;

@RestControllerAdvice
public class ApiExceptionHandler {

	@ExceptionHandler(MethodArgumentNotValidException.class)
	ResponseEntity<ApiErrorResponse> validationError(
			MethodArgumentNotValidException exception,
			HttpServletRequest request) {
		return validation(request, exception.getBindingResult().getFieldErrors().stream()
				.map(fieldError -> fieldError.getField())
				.distinct()
				.sorted()
				.toList());
	}

	@ExceptionHandler({
			HttpMessageNotReadableException.class,
			HandlerMethodValidationException.class,
			MethodArgumentTypeMismatchException.class})
	ResponseEntity<ApiErrorResponse> unreadableRequest(Exception exception, HttpServletRequest request) {
		List<String> details = exception instanceof MethodArgumentTypeMismatchException mismatch
				? List.of(mismatch.getName())
				: List.of();
		return validation(request, details);
	}

	@ExceptionHandler(InvalidRequestException.class)
	ResponseEntity<ApiErrorResponse> invalidRequest(InvalidRequestException exception, HttpServletRequest request) {
		return validation(request, exception.fields().stream().distinct().sorted().toList());
	}

	@ExceptionHandler(IllegalArgumentException.class)
	ResponseEntity<ApiErrorResponse> invalidDomainValue(HttpServletRequest request) {
		// Domain records re-check what bean validation already checked; reaching this means a bypassed check.
		return validation(request, List.of());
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

	@ExceptionHandler(IdempotencyKeyReusedException.class)
	ResponseEntity<ApiErrorResponse> idempotencyKeyReused(HttpServletRequest request) {
		return error(
				request,
				HttpStatus.CONFLICT,
				"IDEMPOTENCY_KEY_REUSED",
				"The Idempotency-Key was already used for a different request.",
				List.of(RequestValues.IDEMPOTENCY_KEY_HEADER));
	}

	@ExceptionHandler(OrderNotFoundException.class)
	ResponseEntity<ApiErrorResponse> notFound(HttpServletRequest request) {
		return error(request, HttpStatus.NOT_FOUND, "NOT_FOUND", "The resource was not found.", List.of());
	}

	@ExceptionHandler(OrderRuleException.class)
	ResponseEntity<ApiErrorResponse> ruleViolation(OrderRuleException exception, HttpServletRequest request) {
		return switch (exception.reason()) {
			case MULTIPLE_STORES -> error(request, HttpStatus.UNPROCESSABLE_CONTENT, "MULTIPLE_STORES",
					"An order can hold baskets of one store only.", exception.fields());
			case PROMOTION_UNAVAILABLE -> error(request, HttpStatus.CONFLICT, "PROMOTION_UNAVAILABLE",
					"A basket is no longer available. Refresh the store's promotions.", exception.fields());
			case ORDER_EXPIRED -> error(request, HttpStatus.CONFLICT, "ORDER_EXPIRED",
					"The order's pickup window has ended.", exception.fields());
			case INVALID_TRANSITION -> error(request, HttpStatus.CONFLICT, "INVALID_ORDER_TRANSITION",
					"The order cannot move to that status from its current one.", exception.fields());
		};
	}

	private static ResponseEntity<ApiErrorResponse> validation(HttpServletRequest request, List<String> details) {
		return error(
				request,
				HttpStatus.BAD_REQUEST,
				"VALIDATION_ERROR",
				"The request does not match its schema.",
				details);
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
