package com.vengaveci.catalog.domain;

/** Fields an owner may change; {@code null} keeps the current value. */
public record ProductPatch(
		String name,
		String description,
		String categoryCode,
		UnitOfMeasure unitOfMeasure,
		Long priceCents) {
}
