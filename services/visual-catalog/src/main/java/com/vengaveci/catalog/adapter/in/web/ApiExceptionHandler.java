package com.vengaveci.catalog.adapter.in.web;

import java.time.Instant;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import com.vengaveci.catalog.application.exception.InvalidRequestException;
import com.vengaveci.catalog.application.exception.ProductAccessDeniedException;
import com.vengaveci.catalog.application.exception.ProductAlreadyExistsException;
import com.vengaveci.catalog.application.exception.ProductNotFoundException;
import com.vengaveci.catalog.application.exception.ReferenceNotFoundException;
import com.vengaveci.catalog.application.usecase.RecordRejectedCatalogAccessUseCase;
import com.vengaveci.catalog.domain.InvalidStateTransitionException;
import com.vengaveci.catalog.domain.ProductNotReadyException;

import jakarta.servlet.http.HttpServletRequest;

@RestControllerAdvice
public class ApiExceptionHandler {

	private static final Logger LOGGER = LoggerFactory.getLogger(ApiExceptionHandler.class);

	private final RecordRejectedCatalogAccessUseCase recordRejectedAccess;

	public ApiExceptionHandler(RecordRejectedCatalogAccessUseCase recordRejectedAccess) {
		this.recordRejectedAccess = recordRejectedAccess;
	}

	@ExceptionHandler({MethodArgumentNotValidException.class, HttpMessageNotReadableException.class})
	ResponseEntity<ApiErrorResponse> validationError(Exception exception, HttpServletRequest request) {
		List<String> details = exception instanceof MethodArgumentNotValidException validationException
				? validationException.getBindingResult().getFieldErrors().stream()
						.map(fieldError -> fieldError.getField())
						.distinct()
						.sorted()
						.toList()
				: List.of();
		return validation(request, details);
	}

	@ExceptionHandler(InvalidRequestException.class)
	ResponseEntity<ApiErrorResponse> invalidRequest(InvalidRequestException exception, HttpServletRequest request) {
		return validation(request, exception.fields().stream().distinct().sorted().toList());
	}

	@ExceptionHandler(ProductAccessDeniedException.class)
	ResponseEntity<ApiErrorResponse> crossTenantAccess(
			ProductAccessDeniedException exception,
			HttpServletRequest request) {
		try {
			recordRejectedAccess.execute(
					exception, actorSubject(), ApiErrorResponseWriter.correlationId(request));
		} catch (RuntimeException auditFailure) {
			// The caller is still denied; a lost record must be visible to operators.
			LOGGER.error(
					"Could not record a rejected cross-tenant attempt: operation={} productId={}",
					exception.operation(),
					exception.productId(),
					auditFailure);
		}
		return forbidden(request);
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

	@ExceptionHandler({ProductNotFoundException.class, MethodArgumentTypeMismatchException.class})
	ResponseEntity<ApiErrorResponse> notFound(HttpServletRequest request) {
		return error(request, HttpStatus.NOT_FOUND, "NOT_FOUND", "The resource was not found.", List.of());
	}

	@ExceptionHandler(ProductAlreadyExistsException.class)
	ResponseEntity<ApiErrorResponse> productAlreadyExists(HttpServletRequest request) {
		return error(
				request,
				HttpStatus.CONFLICT,
				"PRODUCT_ALREADY_EXISTS",
				"The tenant already has a product with this name or from this template.",
				List.of());
	}

	@ExceptionHandler(InvalidStateTransitionException.class)
	ResponseEntity<ApiErrorResponse> invalidStateTransition(HttpServletRequest request) {
		return error(
				request,
				HttpStatus.CONFLICT,
				"INVALID_STATE_TRANSITION",
				"The product cannot move to the requested state.",
				List.of());
	}

	@ExceptionHandler(ReferenceNotFoundException.class)
	ResponseEntity<ApiErrorResponse> referenceNotFound(
			ReferenceNotFoundException exception,
			HttpServletRequest request) {
		return error(
				request,
				HttpStatus.UNPROCESSABLE_ENTITY,
				"REFERENCE_NOT_FOUND",
				"The request names a category or template that does not exist.",
				List.of(exception.field()));
	}

	@ExceptionHandler(ProductNotReadyException.class)
	ResponseEntity<ApiErrorResponse> productNotReady(HttpServletRequest request) {
		return error(
				request,
				HttpStatus.UNPROCESSABLE_ENTITY,
				"PRODUCT_NOT_READY",
				"The product needs a name and a price above zero before publication.",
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

	private static String actorSubject() {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		return authentication == null ? "unknown" : authentication.getName();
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
