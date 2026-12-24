package com.vengaveci.store.domain;

public record StorePatch(
		String commercialName,
		String city,
		String neighborhood,
		String openingHours,
		Boolean pickupEnabled) {
}
