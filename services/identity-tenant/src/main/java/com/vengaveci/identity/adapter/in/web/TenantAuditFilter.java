package com.vengaveci.identity.adapter.in.web;

import java.io.IOException;
import java.util.UUID;

import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;
import org.springframework.util.StringUtils;
import org.springframework.web.filter.OncePerRequestFilter;

import com.vengaveci.identity.application.usecase.RecordRejectedTenantAttemptUseCase;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

public class TenantAuditFilter extends OncePerRequestFilter {

	public static final String CORRELATION_ID_HEADER = "X-Correlation-Id";
	public static final String CORRELATION_ID_ATTRIBUTE = "tenantAuditCorrelationId";
	public static final String AUDIT_RECORDED_ATTRIBUTE = "tenantAuditRecorded";

	private final RecordRejectedTenantAttemptUseCase recordRejectedAttempt;

	public TenantAuditFilter(RecordRejectedTenantAttemptUseCase recordRejectedAttempt) {
		this.recordRejectedAttempt = recordRejectedAttempt;
	}

	@Override
	protected boolean shouldNotFilter(HttpServletRequest request) {
		return !("POST".equals(request.getMethod())
				&& "/api/v1/tenants".equals(request.getRequestURI()));
	}

	@Override
	protected void doFilterInternal(
			HttpServletRequest request,
			HttpServletResponse response,
			FilterChain filterChain) throws ServletException, IOException {
		String correlationId = request.getHeader(CORRELATION_ID_HEADER);
		if (!StringUtils.hasText(correlationId)) {
			correlationId = UUID.randomUUID().toString();
		}
		request.setAttribute(CORRELATION_ID_ATTRIBUTE, correlationId);
		response.setHeader(CORRELATION_ID_HEADER, correlationId);

		try {
			filterChain.doFilter(request, response);
		} finally {
			if (!Boolean.TRUE.equals(request.getAttribute(AUDIT_RECORDED_ATTRIBUTE))) {
				recordRejectedAttempt.execute(actorSubject(), correlationId);
			}
		}
	}

	private static String actorSubject() {
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		if (authentication instanceof JwtAuthenticationToken jwtAuthentication
				&& authentication.isAuthenticated()) {
			String subject = jwtAuthentication.getToken().getSubject();
			return StringUtils.hasText(subject) ? subject : "anonymous";
		}
		return "anonymous";
	}
}
