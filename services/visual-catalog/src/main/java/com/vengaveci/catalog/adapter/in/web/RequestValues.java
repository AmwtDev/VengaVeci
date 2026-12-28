package com.vengaveci.catalog.adapter.in.web;

import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import com.vengaveci.catalog.application.exception.InvalidRequestException;
import com.vengaveci.catalog.domain.ProductStatus;
import com.vengaveci.catalog.domain.UnitOfMeasure;

/** Parses request values whose errors must be 400 VALIDATION_ERROR naming the field. */
final class RequestValues {

	private static final Pattern CATEGORY_CODE = Pattern.compile("^[A-Z][A-Z0-9_]{0,39}$");

	private RequestValues() {
	}

	static String categoryCode(String value, String field) {
		if (value == null) {
			return null;
		}
		if (!CATEGORY_CODE.matcher(value).matches()) {
			throw invalid(field);
		}
		return value;
	}

	static ProductStatus status(String value, String field) {
		return value == null ? null : parse(ProductStatus.class, value, field);
	}

	static UnitOfMeasure unitOfMeasure(String value, String field) {
		return value == null ? null : parse(UnitOfMeasure.class, value, field);
	}

	static UUID uuid(String value, String field) {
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

	private static <E extends Enum<E>> E parse(Class<E> type, String value, String field) {
		try {
			// Enum values are case-sensitive, as in the contract.
			return Enum.valueOf(type, value);
		} catch (IllegalArgumentException exception) {
			throw invalid(field);
		}
	}

	private static InvalidRequestException invalid(String field) {
		return new InvalidRequestException(List.of(field));
	}
}
