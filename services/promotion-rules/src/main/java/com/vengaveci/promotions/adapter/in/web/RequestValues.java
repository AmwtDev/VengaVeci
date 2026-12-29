package com.vengaveci.promotions.adapter.in.web;

import java.util.List;
import java.util.UUID;

import com.vengaveci.promotions.application.exception.InvalidRequestException;
import com.vengaveci.promotions.domain.PromotionStatus;

/** Parses request values whose errors must be 400 VALIDATION_ERROR naming the field. */
final class RequestValues {

	private RequestValues() {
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

	static PromotionStatus optionalStatus(String value) {
		if (value == null) {
			return null;
		}
		try {
			return PromotionStatus.valueOf(value);
		} catch (IllegalArgumentException exception) {
			throw invalid("status");
		}
	}

	static InvalidRequestException invalid(String field) {
		return new InvalidRequestException(List.of(field));
	}
}
