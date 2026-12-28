package com.vengaveci.sales.adapter.in.web;

import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import com.vengaveci.sales.application.exception.InvalidRequestException;

/** Parses request values whose errors must be 400 VALIDATION_ERROR naming the field. */
final class RequestValues {

	static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
	private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("^[A-Za-z0-9._:-]{1,100}$");

	private RequestValues() {
	}

	/** Sales require the key (02 Synchronous API Specification, section 2). */
	static String requiredIdempotencyKey(String value) {
		if (value == null || !IDEMPOTENCY_KEY.matcher(value).matches()) {
			throw invalid(IDEMPOTENCY_KEY_HEADER);
		}
		return value;
	}

	static UUID uuid(String value, String field) {
		if (value == null) {
			throw invalid(field);
		}
		return optionalUuid(value, field);
	}

	static UUID optionalUuid(String value, String field) {
		if (value == null) {
			return null;
		}
		try {
			UUID parsed = UUID.fromString(value);
			if (!parsed.toString().equalsIgnoreCase(value)) {
				throw invalid(field);
			}
			return parsed;
		} catch (IllegalArgumentException exception) {
			throw invalid(field);
		}
	}

	static int limit(Integer value, int defaultValue, int max) {
		if (value == null) {
			return defaultValue;
		}
		if (value < 1 || value > max) {
			throw invalid("limit");
		}
		return value;
	}

	static InvalidRequestException invalid(String field) {
		return new InvalidRequestException(List.of(field));
	}
}
