package com.vengaveci.analytics.adapter.in.web;

import java.time.Instant;
import java.util.List;

public record ApiErrorResponse(
		String code,
		String message,
		List<String> details,
		String correlationId,
		Instant timestamp) {
}
