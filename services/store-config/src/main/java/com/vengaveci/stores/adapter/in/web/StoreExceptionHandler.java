package com.vengaveci.stores.adapter.in.web;

import java.time.Instant;

import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

import com.vengaveci.stores.application.exception.StoreAlreadyExistsException;
import com.vengaveci.stores.application.exception.StoreNotFoundException;
import com.vengaveci.stores.domain.InvalidStoreDataException;
import com.vengaveci.stores.domain.InvalidStoreStateException;

@RestControllerAdvice
public class StoreExceptionHandler {

	@ExceptionHandler(StoreAlreadyExistsException.class)
	ResponseEntity<ApiError> storeAlreadyExists() {
		return error(HttpStatus.CONFLICT, "STORE_ALREADY_EXISTS", "An owner can have only one store.");
	}

	@ExceptionHandler(StoreNotFoundException.class)
	ResponseEntity<ApiError> storeNotFound() {
		return error(HttpStatus.NOT_FOUND, "STORE_NOT_FOUND", "Store was not found.");
	}

	@ExceptionHandler(InvalidStoreDataException.class)
	ResponseEntity<ApiError> invalidStoreData(InvalidStoreDataException exception) {
		return error(HttpStatus.BAD_REQUEST, "INVALID_STORE_DATA", exception.getMessage());
	}

	@ExceptionHandler(InvalidStoreStateException.class)
	ResponseEntity<ApiError> invalidStoreState(InvalidStoreStateException exception) {
		return error(HttpStatus.CONFLICT, "INVALID_STORE_STATE", exception.getMessage());
	}

	private static ResponseEntity<ApiError> error(HttpStatus status, String code, String message) {
		return ResponseEntity.status(status).body(new ApiError(code, message, Instant.now()));
	}

	public record ApiError(String code, String message, Instant timestamp) {
	}
}
