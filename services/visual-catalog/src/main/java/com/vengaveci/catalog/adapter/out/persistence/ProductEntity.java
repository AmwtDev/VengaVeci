package com.vengaveci.catalog.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;

import com.vengaveci.catalog.domain.Product;
import com.vengaveci.catalog.domain.ProductStatus;
import com.vengaveci.catalog.domain.UnitOfMeasure;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "product")
public class ProductEntity {

	@Id
	private UUID id;

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Column(name = "template_id")
	private UUID templateId;

	@Column(name = "category_code", nullable = false, length = 40)
	private String categoryCode;

	@Column(nullable = false, length = 120)
	private String name;

	@Column(length = 500)
	private String description;

	@Enumerated(EnumType.STRING)
	@Column(name = "unit_of_measure", nullable = false, length = 20)
	private UnitOfMeasure unitOfMeasure;

	@Column(name = "price_cents", nullable = false)
	private long priceCents;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private ProductStatus status;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected ProductEntity() {
	}

	ProductEntity(Product product) {
		id = product.id();
		tenantId = product.tenantId();
		templateId = product.templateId();
		categoryCode = product.categoryCode();
		name = product.name();
		description = product.description();
		unitOfMeasure = product.unitOfMeasure();
		priceCents = product.priceCents();
		status = product.status();
		createdAt = product.createdAt();
		updatedAt = product.updatedAt();
	}

	Product toDomain() {
		return new Product(
				id,
				tenantId,
				templateId,
				categoryCode,
				name,
				description,
				unitOfMeasure,
				priceCents,
				status,
				createdAt,
				updatedAt);
	}
}
