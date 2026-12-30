package com.vengaveci.catalog.application.usecase;

import java.util.UUID;

import com.vengaveci.catalog.domain.UnitOfMeasure;

/** An owner's request to create a product. With a template, a missing field takes the template's value. */
public record NewProduct(
		UUID templateId,
		String categoryCode,
		String name,
		String description,
		UnitOfMeasure unitOfMeasure,
		long priceCents) {
}
