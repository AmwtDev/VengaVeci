package com.vengaveci.waste.adapter.in.web;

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

import com.vengaveci.waste.application.exception.EvidenceLimitReachedException;
import com.vengaveci.waste.application.exception.EvidenceNotFoundException;
import com.vengaveci.waste.application.exception.EvidenceNotUploadedException;
import com.vengaveci.waste.application.exception.EvidenceRejectedException;
import com.vengaveci.waste.application.exception.ExpenseNotFoundException;
import com.vengaveci.waste.application.exception.IdempotencyKeyReusedException;
import com.vengaveci.waste.application.exception.InvalidRequestException;
import com.vengaveci.waste.application.exception.WasteNotFoundException;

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

	@ExceptionHandler(ExpenseNotFoundException.class)
	ResponseEntity<ApiErrorResponse> expenseNotFound(HttpServletRequest request) {
		return error(request, HttpStatus.NOT_FOUND, "EXPENSE_NOT_FOUND", "The expense was not found.", List.of());
	}

	@ExceptionHandler(WasteNotFoundException.class)
	ResponseEntity<ApiErrorResponse> wasteNotFound(HttpServletRequest request) {
		return error(request, HttpStatus.NOT_FOUND, "WASTE_NOT_FOUND", "The waste record was not found.", List.of());
	}

	@ExceptionHandler(EvidenceNotFoundException.class)
	ResponseEntity<ApiErrorResponse> evidenceNotFound(HttpServletRequest request) {
		return error(request, HttpStatus.NOT_FOUND, "EVIDENCE_NOT_FOUND", "The evidence was not found.", List.of());
	}

	@ExceptionHandler(EvidenceLimitReachedException.class)
	ResponseEntity<ApiErrorResponse> evidenceLimitReached(HttpServletRequest request) {
		return error(request, HttpStatus.CONFLICT, "EVIDENCE_LIMIT_REACHED",
				"The waste record already has the most evidence photographs allowed.", List.of());
	}

	@ExceptionHandler(EvidenceNotUploadedException.class)
	ResponseEntity<ApiErrorResponse> evidenceNotUploaded(HttpServletRequest request) {
		return error(request, HttpStatus.CONFLICT, "EVIDENCE_NOT_UPLOADED",
				"The photograph has not been uploaded yet.", List.of());
	}

	@ExceptionHandler(EvidenceRejectedException.class)
	ResponseEntity<ApiErrorResponse> evidenceRejected(HttpServletRequest request) {
		return error(request, HttpStatus.UNPROCESSABLE_CONTENT, "EVIDENCE_REJECTED",
				"The uploaded file is not an allowed image or is too large; it was removed.", List.of());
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
