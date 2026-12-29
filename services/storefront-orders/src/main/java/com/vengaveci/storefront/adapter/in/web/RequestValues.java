package com.vengaveci.storefront.adapter.in.web;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import com.vengaveci.storefront.application.exception.InvalidRequestException;

/** Parses request values whose errors must be 400 VALIDATION_ERROR naming the field. */
final class RequestValues {

	static final String IDEMPOTENCY_KEY_HEADER = "Idempotency-Key";
	private static final Pattern IDEMPOTENCY_KEY = Pattern.compile("^[A-Za-z0-9._:-]{1,100}$");
	private static final Pattern CURSOR = Pattern.compile("^[1-9][0-9]{0,18}$");

	private RequestValues() {
	}

	static String idempotencyKey(String value) {
		if (value == null) {
			return null;
		}
		if (!IDEMPOTENCY_KEY.matcher(value).matches()) {
			throw invalid(IDEMPOTENCY_KEY_HEADER);
		}
		return value;
	}

	static UUID uuid(String value, String field) {
		if (value == null) {
			throw invalid(field);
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

	static UUID optionalUuid(String value, String field) {
		return value == null ? null : uuid(value, field);
	}

	static LocalDate date(String value, String field) {
		if (value == null) {
			return null;
		}
		try {
			return LocalDate.parse(value);
		} catch (DateTimeParseException exception) {
			throw invalid(field);
		}
	}

	static <E extends Enum<E>> E enumValue(Class<E> type, String value, String field) {
		if (value == null) {
			return null;
		}
		try {
			return Enum.valueOf(type, value);
		} catch (IllegalArgumentException exception) {
			throw invalid(field);
		}
	}

	static Long cursor(String value) {
		if (value == null) {
			return null;
		}
		if (!CURSOR.matcher(value).matches()) {
			throw invalid("cursor");
		}
		try {
			return Long.parseLong(value);
		} catch (NumberFormatException exception) {
			throw invalid("cursor");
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
