package com.vengaveci.stores.adapter.out.persistence;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.UUID;

import com.vengaveci.stores.domain.OpeningHour;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;

@Entity
@Table(name = "store_opening_hours")
public class OpeningHourEntity {

	@Id
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "store_id", nullable = false)
	private StoreEntity store;

	@Enumerated(EnumType.STRING)
	@Column(name = "day_of_week", nullable = false, length = 9)
	private DayOfWeek dayOfWeek;

	@Column(name = "opens_at", nullable = false)
	private LocalTime opensAt;

	@Column(name = "closes_at", nullable = false)
	private LocalTime closesAt;

	protected OpeningHourEntity() {
	}

	OpeningHourEntity(StoreEntity store, OpeningHour openingHour) {
		this.id = UUID.randomUUID();
		this.store = store;
		this.dayOfWeek = openingHour.dayOfWeek();
		this.opensAt = openingHour.opensAt();
		this.closesAt = openingHour.closesAt();
	}

	OpeningHour toDomain() {
		return new OpeningHour(dayOfWeek, opensAt, closesAt);
	}
}
