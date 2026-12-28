package com.vengaveci.catalog.domain;

import java.util.UUID;

/** A global product a tenant can adopt; it carries no price, because prices belong to the tenant. */
public record ProductTemplate(
		UUID id,
		String categoryCode,
		String code,
		String name,
		String description,
		UnitOfMeasure unitOfMeasure) {
}
