package com.vengaveci.sales.adapter.in.web;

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

import com.vengaveci.sales.application.exception.CatalogUnavailableException;
import com.vengaveci.sales.application.exception.IdempotencyKeyReusedException;
import com.vengaveci.sales.application.exception.InvalidRequestException;
import com.vengaveci.sales.application.exception.PriceMismatchException;
import com.vengaveci.sales.application.exception.ProductNotForSaleException;
import com.vengaveci.sales.application.exception.SaleNotFoundException;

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

	@ExceptionHandler(PriceMismatchException.class)
	ResponseEntity<ApiErrorResponse> priceMismatch(PriceMismatchException exception, HttpServletRequest request) {
		return error(
				request,
				HttpStatus.CONFLICT,
				"PRICE_MISMATCH",
				"A client price differs from the current catalog price. Refresh the catalog and retry.",
				exception.fields());
	}

	@ExceptionHandler(ProductNotForSaleException.class)
	ResponseEntity<ApiErrorResponse> productNotForSale(ProductNotForSaleException exception, HttpServletRequest request) {
		return error(
				request,
				HttpStatus.UNPROCESSABLE_ENTITY,
				"PRODUCT_NOT_FOR_SALE",
				"A product does not exist in the tenant's catalog or is not published.",
				exception.fields());
	}

	@ExceptionHandler(SaleNotFoundException.class)
	ResponseEntity<ApiErrorResponse> saleNotFound(HttpServletRequest request) {
		return error(request, HttpStatus.NOT_FOUND, "NOT_FOUND", "The resource was not found.", List.of());
	}

	@ExceptionHandler(CatalogUnavailableException.class)
	ResponseEntity<ApiErrorResponse> catalogUnavailable(HttpServletRequest request) {
		return error(
				request,
				HttpStatus.SERVICE_UNAVAILABLE,
				"CATALOG_UNAVAILABLE",
				"The catalog could not confirm the prices. The sale was not recorded; retry with the same Idempotency-Key.",
				List.of());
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
