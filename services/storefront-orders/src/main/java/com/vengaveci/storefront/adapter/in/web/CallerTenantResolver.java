package com.vengaveci.storefront.adapter.in.web;

import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.stereotype.Component;

/** The only place that decides the caller's tenant: the verified {@code tenant_id} claim. */
@Component
public class CallerTenantResolver {

	static final String TENANT_CLAIM = "tenant_id";

	public UUID resolve(Jwt jwt) {
		String tenantId = jwt.getClaimAsString(TENANT_CLAIM);
		if (tenantId == null || tenantId.isBlank()) {
			throw denied();
		}
		try {
			return UUID.fromString(tenantId);
		} catch (IllegalArgumentException exception) {
			throw denied();
		}
	}

	private static AccessDeniedException denied() {
		return new AccessDeniedException("The caller's role or tenant does not allow the operation.");
	}
}
