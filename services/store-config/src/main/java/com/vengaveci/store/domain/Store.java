package com.vengaveci.store.domain;

import java.time.Instant;
import java.util.UUID;

public record Store(
		UUID id,
		UUID tenantId,
		String commercialName,
		String city,
		String neighborhood,
		String openingHours,
		boolean pickupEnabled,
		StoreStatus status,
		Instant createdAt,
		Instant updatedAt) {

	public static Store create(
			UUID tenantId,
			String commercialName,
			String city,
			String neighborhood,
			String openingHours,
			boolean pickupEnabled) {
		Instant now = Instant.now();
		return new Store(
				UUID.randomUUID(),
				tenantId,
				commercialName,
				city,
				neighborhood,
				openingHours,
				pickupEnabled,
				StoreStatus.DRAFT,
				now,
				now);
	}

	public Store update(StorePatch patch) {
		return new Store(
				id,
				tenantId,
				valueOrCurrent(patch.commercialName(), commercialName),
				valueOrCurrent(patch.city(), city),
				valueOrCurrent(patch.neighborhood(), neighborhood),
				valueOrCurrent(patch.openingHours(), openingHours),
				patch.pickupEnabled() == null ? pickupEnabled : patch.pickupEnabled(),
				status,
				createdAt,
				Instant.now());
	}

	public Store activate() {
		if (status == StoreStatus.ACTIVE) {
			throw new InvalidStateTransitionException();
		}
		if (!hasText(commercialName) || !hasText(city)) {
			throw new StoreNotReadyException();
		}
		return new Store(
				id,
				tenantId,
				commercialName,
				city,
				neighborhood,
				openingHours,
				pickupEnabled,
				StoreStatus.ACTIVE,
				createdAt,
				Instant.now());
	}

	private static String valueOrCurrent(String value, String current) {
		return value == null ? current : value;
	}

	private static boolean hasText(String value) {
		return value != null && !value.isBlank();
	}
}
