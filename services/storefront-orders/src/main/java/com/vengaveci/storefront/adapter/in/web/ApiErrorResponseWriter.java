package com.vengaveci.storefront.adapter.in.web;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.ObjectMapper;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

@Component
public class ApiErrorResponseWriter {

	private final ObjectMapper objectMapper;

	public ApiErrorResponseWriter(ObjectMapper objectMapper) {
		this.objectMapper = objectMapper;
	}

	public void write(
			HttpServletRequest request,
			HttpServletResponse response,
			HttpStatus status,
			String code,
			String message,
			List<String> details) throws IOException {
		response.setStatus(status.value());
		response.setContentType(MediaType.APPLICATION_JSON_VALUE);
		objectMapper.writeValue(response.getOutputStream(), new ApiErrorResponse(
				code,
				message,
				details,
				correlationId(request),
				Instant.now()));
	}

	public static String correlationId(HttpServletRequest request) {
		Object value = request.getAttribute(CorrelationIdFilter.CORRELATION_ID_ATTRIBUTE);
		return value instanceof String correlationId ? correlationId : UUID.randomUUID().toString();
	}
}
