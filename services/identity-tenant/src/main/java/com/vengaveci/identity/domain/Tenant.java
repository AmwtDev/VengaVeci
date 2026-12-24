package com.vengaveci.identity.domain;

import java.time.Instant;
import java.util.UUID;

public record Tenant(
		UUID id,
		String name,
		TenantStatus status,
		Instant createdAt) {

	public Tenant {
		if (id == null || name == null || status == null || createdAt == null) {
			throw new IllegalArgumentException("Tenant fields are required.");
		}
		name = new TenantName(name).value();
	}

	public static Tenant create(String name) {
		return new Tenant(UUID.randomUUID(), name, TenantStatus.ACTIVE, Instant.now());
	}
}
