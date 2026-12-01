package com.vengaveci.stores.domain;

import java.time.DayOfWeek;
import java.time.LocalTime;

public record OpeningHour(
		DayOfWeek dayOfWeek,
		LocalTime opensAt,
		LocalTime closesAt) {

	public OpeningHour {
		if (dayOfWeek == null || opensAt == null || closesAt == null) {
			throw new InvalidStoreDataException("Opening-hour fields are required.");
		}
		if (!opensAt.isBefore(closesAt)) {
			throw new InvalidStoreDataException("Opening hours must end after they start.");
		}
	}
}
