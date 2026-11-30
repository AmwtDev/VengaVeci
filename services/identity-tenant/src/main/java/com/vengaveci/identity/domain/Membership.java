package com.vengaveci.identity.domain;

import java.time.Instant;
import java.util.UUID;

public record Membership(
		UUID id,
		String userId,
		UUID tenantId,
		MembershipRole role,
		MembershipStatus status,
		Instant createdAt,
		Instant updatedAt) {

	public Membership {
		if (id == null || userId == null || userId.isBlank() || tenantId == null || role == null
				|| status == null || createdAt == null || updatedAt == null) {
			throw new IllegalArgumentException("Membership fields are required.");
		}
		userId = userId.trim();
	}

	public static Membership activeOwner(String userId, UUID tenantId) {
		Instant now = Instant.now();
		return new Membership(UUID.randomUUID(), userId, tenantId, MembershipRole.OWNER,
				MembershipStatus.ACTIVE, now, now);
	}
}
