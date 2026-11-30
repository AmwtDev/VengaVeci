package com.vengaveci.identity.domain;

import java.time.Instant;
import java.util.UUID;

public record Tenant(
		UUID id,
		String name,
		TenantStatus status,
		Instant createdAt,
		Instant updatedAt) {

	public Tenant {
		if (id == null || name == null || name.isBlank() || status == null
				|| createdAt == null || updatedAt == null) {
			throw new IllegalArgumentException("Tenant fields are required.");
		}
		name = name.trim();
		if (name.length() > 120) {
			throw new IllegalArgumentException("Tenant name cannot exceed 120 characters.");
		}
	}

	public static Tenant create(String name) {
		Instant now = Instant.now();
		return new Tenant(UUID.randomUUID(), name, TenantStatus.ACTIVE, now, now);
	}
}
