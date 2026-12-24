package com.vengaveci.store.adapter.in.web;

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

import com.vengaveci.store.application.exception.StoreAccessDeniedException;
import com.vengaveci.store.application.exception.StoreNotFoundException;
import com.vengaveci.store.application.usecase.RecordRejectedStoreAccessUseCase;
import com.vengaveci.store.domain.InvalidStateTransitionException;
import com.vengaveci.store.domain.StoreNotReadyException;

import jakarta.servlet.http.HttpServletRequest;

@RestControllerAdvice
public class ApiExceptionHandler {

	private static final Logger LOGGER = LoggerFactory.getLogger(ApiExceptionHandler.class);

	private final RecordRejectedStoreAccessUseCase recordRejectedAccess;

	public ApiExceptionHandler(RecordRejectedStoreAccessUseCase recordRejectedAccess) {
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
		return error(
				request,
				HttpStatus.BAD_REQUEST,
				"VALIDATION_ERROR",
				"The request does not match its schema.",
				details);
	}

	@ExceptionHandler(StoreAccessDeniedException.class)
	ResponseEntity<ApiErrorResponse> crossTenantAccess(
			StoreAccessDeniedException exception,
			HttpServletRequest request) {
		try {
			recordRejectedAccess.execute(
					exception, actorSubject(), ApiErrorResponseWriter.correlationId(request));
		} catch (RuntimeException auditFailure) {
			// The caller is still denied; a lost record must be visible to operators.
			LOGGER.error(
					"Could not record a rejected cross-tenant attempt: operation={} storeId={}",
					exception.operation(),
					exception.storeId(),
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
