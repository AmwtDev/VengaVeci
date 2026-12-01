package com.vengaveci.stores.domain;

import java.time.DayOfWeek;
import java.time.Instant;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

public record Store(
		UUID id,
		String tenantId,
		String ownerId,
		String commercialName,
		String city,
		String neighborhood,
		List<OpeningHour> openingHours,
		boolean pickupEnabled,
		StoreStatus status,
		Instant createdAt,
		Instant updatedAt) {

	public Store {
		if (id == null || tenantId == null || tenantId.isBlank()
				|| ownerId == null || ownerId.isBlank()
				|| status == null || createdAt == null || updatedAt == null) {
			throw new InvalidStoreDataException("Required store fields are missing.");
		}
		tenantId = tenantId.trim();
		if (tenantId.length() > 255) {
			throw new InvalidStoreDataException("Store tenant identifier cannot exceed 255 characters.");
		}
		ownerId = ownerId.trim();
		if (ownerId.length() > 255) {
			throw new InvalidStoreDataException("Store owner identifier cannot exceed 255 characters.");
		}
		commercialName = requiredText(commercialName, "commercial name", 120);
		city = requiredText(city, "city", 100);
		neighborhood = requiredText(neighborhood, "neighborhood", 100);
		if (openingHours == null) {
			openingHours = List.of();
		} else {
			openingHours = openingHours.stream()
					.sorted(Comparator.comparing(OpeningHour::dayOfWeek)
							.thenComparing(OpeningHour::opensAt))
					.toList();
		}
		validateNoOverlappingHours(openingHours);
	}

	public static Store create(
			String ownerId,
			String tenantId,
			String commercialName,
			String city,
			String neighborhood,
			List<OpeningHour> openingHours,
			boolean pickupEnabled) {
		Instant now = Instant.now();
		return new Store(
				UUID.randomUUID(),
				tenantId,
				ownerId,
				commercialName,
				city,
				neighborhood,
				openingHours,
				pickupEnabled,
				StoreStatus.DRAFT,
				now,
				now);
	}

	public Store update(
			String commercialName,
			String city,
			String neighborhood,
			List<OpeningHour> openingHours,
			boolean pickupEnabled) {
		return new Store(
				id,
				tenantId,
				ownerId,
				commercialName,
				city,
				neighborhood,
				openingHours,
				pickupEnabled,
				status,
				createdAt,
				Instant.now());
	}

	public Store activate() {
		if (status != StoreStatus.DRAFT) {
			throw new InvalidStoreStateException("Only a draft store can be activated.");
		}
		return new Store(
				id,
				tenantId,
				ownerId,
				commercialName,
				city,
				neighborhood,
				openingHours,
				pickupEnabled,
				StoreStatus.ACTIVE,
				createdAt,
				Instant.now());
	}

	private static String requiredText(String value, String field, int maxLength) {
		if (value == null || value.isBlank()) {
			throw new InvalidStoreDataException("Store " + field + " is required.");
		}
		String normalized = value.trim();
		if (normalized.length() > maxLength) {
			throw new InvalidStoreDataException(
					"Store " + field + " cannot exceed " + maxLength + " characters.");
		}
		return normalized;
	}

	private static void validateNoOverlappingHours(List<OpeningHour> hours) {
		Map<DayOfWeek, List<OpeningHour>> byDay = hours.stream()
				.collect(Collectors.groupingBy(OpeningHour::dayOfWeek));
		for (List<OpeningHour> dayHours : byDay.values()) {
			List<OpeningHour> ordered = dayHours.stream()
					.sorted(Comparator.comparing(OpeningHour::opensAt))
					.toList();
			for (int index = 1; index < ordered.size(); index++) {
				if (ordered.get(index - 1).closesAt().isAfter(ordered.get(index).opensAt())) {
					throw new InvalidStoreDataException("Opening-hour intervals cannot overlap.");
				}
			}
		}
	}
}
