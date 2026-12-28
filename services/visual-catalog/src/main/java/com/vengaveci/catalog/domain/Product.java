package com.vengaveci.catalog.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * A tenant's product. It may be based on a global template, but its name, price, and publication status
 * belong to the tenant (01 Data Model by Service, section 3.3). Prices are integer cents.
 */
public record Product(
		UUID id,
		UUID tenantId,
		UUID templateId,
		String categoryCode,
		String name,
		String description,
		UnitOfMeasure unitOfMeasure,
		long priceCents,
		ProductStatus status,
		Instant createdAt,
		Instant updatedAt) {

	public static final long MAX_PRICE_CENTS = 100_000_000L;

	public Product {
		if (priceCents < 0 || priceCents > MAX_PRICE_CENTS) {
			throw new IllegalArgumentException("priceCents is out of range.");
		}
	}

	public static Product create(
			UUID tenantId,
			UUID templateId,
			String categoryCode,
			String name,
			String description,
			UnitOfMeasure unitOfMeasure,
			long priceCents) {
		Instant now = Instant.now();
		return new Product(
				UUID.randomUUID(),
				tenantId,
				templateId,
				categoryCode,
				name,
				description,
				unitOfMeasure,
				priceCents,
				ProductStatus.DRAFT,
				now,
				now);
	}

	public Product update(ProductPatch patch) {
		return new Product(
				id,
				tenantId,
				templateId,
				valueOrCurrent(patch.categoryCode(), categoryCode),
				valueOrCurrent(patch.name(), name),
				valueOrCurrent(patch.description(), description),
				patch.unitOfMeasure() == null ? unitOfMeasure : patch.unitOfMeasure(),
				patch.priceCents() == null ? priceCents : patch.priceCents(),
				status,
				createdAt,
				Instant.now());
	}

	public Product publish() {
		if (status == ProductStatus.PUBLISHED) {
			throw new InvalidStateTransitionException();
		}
		if (priceCents <= 0 || name == null || name.isBlank()) {
			throw new ProductNotReadyException();
		}
		return withStatus(ProductStatus.PUBLISHED);
	}

	public Product withdraw() {
		if (status != ProductStatus.PUBLISHED) {
			throw new InvalidStateTransitionException();
		}
		return withStatus(ProductStatus.DRAFT);
	}

	private Product withStatus(ProductStatus newStatus) {
		return new Product(
				id,
				tenantId,
				templateId,
				categoryCode,
				name,
				description,
				unitOfMeasure,
				priceCents,
				newStatus,
				createdAt,
				Instant.now());
	}

	private static String valueOrCurrent(String value, String current) {
		return value == null ? current : value;
	}
}
