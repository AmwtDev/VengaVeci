package com.vengaveci.stores.adapter.out.persistence;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.vengaveci.stores.domain.OpeningHour;
import com.vengaveci.stores.domain.Store;
import com.vengaveci.stores.domain.StoreStatus;

import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;

@Entity
@Table(name = "stores")
public class StoreEntity {

	@Id
	private UUID id;

	@Column(name = "tenant_id", nullable = false, length = 255, unique = true)
	private String tenantId;

	@Column(name = "owner_user_id", nullable = false, length = 255)
	private String ownerId;

	@Column(name = "commercial_name", nullable = false, length = 120)
	private String commercialName;

	@Column(nullable = false, length = 100)
	private String city;

	@Column(nullable = false, length = 100)
	private String neighborhood;

	@Column(name = "pickup_enabled", nullable = false)
	private boolean pickupEnabled;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private StoreStatus status;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	@OneToMany(mappedBy = "store", cascade = CascadeType.ALL, orphanRemoval = true)
	@OrderBy("dayOfWeek ASC, opensAt ASC")
	private List<OpeningHourEntity> openingHours = new ArrayList<>();

	protected StoreEntity() {
	}

	StoreEntity(Store store) {
		this.id = store.id();
		this.tenantId = store.tenantId();
		this.ownerId = store.ownerId();
		this.commercialName = store.commercialName();
		this.city = store.city();
		this.neighborhood = store.neighborhood();
		this.pickupEnabled = store.pickupEnabled();
		this.status = store.status();
		this.createdAt = store.createdAt();
		this.updatedAt = store.updatedAt();
		store.openingHours().forEach(hour -> openingHours.add(new OpeningHourEntity(this, hour)));
	}

	Store toDomain() {
		List<OpeningHour> hours = openingHours.stream()
				.map(OpeningHourEntity::toDomain)
				.toList();
		return new Store(
				id,
				tenantId,
				ownerId,
				commercialName,
				city,
				neighborhood,
				hours,
				pickupEnabled,
				status,
				createdAt,
				updatedAt);
	}

	public UUID getId() {
		return id;
	}
}
