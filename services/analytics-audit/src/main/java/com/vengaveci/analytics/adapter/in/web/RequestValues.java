package com.vengaveci.analytics.adapter.in.web;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.List;
import java.util.regex.Pattern;

import com.vengaveci.analytics.application.exception.InvalidRequestException;

/** Parses request values whose errors must be 400 VALIDATION_ERROR naming the field. */
final class RequestValues {

	private static final Pattern CURSOR = Pattern.compile("^[1-9][0-9]{0,18}$");

	private RequestValues() {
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
