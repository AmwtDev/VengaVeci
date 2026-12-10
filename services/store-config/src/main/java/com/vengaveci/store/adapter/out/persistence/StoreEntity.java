package com.vengaveci.store.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;

import com.vengaveci.store.domain.Store;
import com.vengaveci.store.domain.StoreStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "store")
public class StoreEntity {

	@Id
	private UUID id;

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Column(name = "commercial_name", nullable = false, length = 120)
	private String commercialName;

	@Column(length = 100)
	private String city;

	@Column(length = 100)
	private String neighborhood;

	@Column(name = "opening_hours", length = 255)
	private String openingHours;

	@Column(name = "pickup_enabled", nullable = false)
	private boolean pickupEnabled;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private StoreStatus status;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected StoreEntity() {
	}

	StoreEntity(Store store) {
		id = store.id();
		tenantId = store.tenantId();
		commercialName = store.commercialName();
		city = store.city();
		neighborhood = store.neighborhood();
		openingHours = store.openingHours();
		pickupEnabled = store.pickupEnabled();
		status = store.status();
		createdAt = store.createdAt();
		updatedAt = store.updatedAt();
	}

	Store toDomain() {
		return new Store(
				id,
				tenantId,
				commercialName,
				city,
				neighborhood,
				openingHours,
				pickupEnabled,
				status,
				createdAt,
				updatedAt);
	}
}
