package com.vengaveci.promotions.adapter.in.web;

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

import com.vengaveci.promotions.application.exception.ConcurrentChangeException;
import com.vengaveci.promotions.application.exception.InvalidRequestException;
import com.vengaveci.promotions.application.exception.PromotionNotFoundException;
import com.vengaveci.promotions.domain.PromotionRuleException;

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

	@ExceptionHandler(PromotionNotFoundException.class)
	ResponseEntity<ApiErrorResponse> notFound(HttpServletRequest request) {
		return error(request, HttpStatus.NOT_FOUND, "NOT_FOUND", "The resource was not found.", List.of());
	}

	@ExceptionHandler(ConcurrentChangeException.class)
	ResponseEntity<ApiErrorResponse> concurrentChange(HttpServletRequest request) {
		return error(
				request,
				HttpStatus.CONFLICT,
				"CONCURRENT_UPDATE",
				"The promotion was changed by another request. Reload it and decide again.",
				List.of());
	}

	@ExceptionHandler(PromotionRuleException.class)
	ResponseEntity<ApiErrorResponse> ruleViolation(PromotionRuleException exception, HttpServletRequest request) {
		return switch (exception.reason()) {
			case BELOW_MINIMUM_PRICE -> error(
					request,
					HttpStatus.UNPROCESSABLE_CONTENT,
					"BELOW_MINIMUM_PRICE",
					"The price is below cost plus the minimum margin. Raise it or give a clearance reason.",
					List.of("priceCents"));
			case EXPIRED -> error(
					request,
					HttpStatus.CONFLICT,
					"PROMOTION_EXPIRED",
					"The promotion's validity has ended.",
					List.of());
			case INVALID_STATE -> error(
					request,
					HttpStatus.CONFLICT,
					"INVALID_PROMOTION_STATE",
					"The promotion is not in a state that allows this operation.",
					List.of());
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
