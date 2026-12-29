package com.vengaveci.analytics.domain;

import java.time.LocalDate;

/** One tenant's indicators for one business day (Sprint 4, S4-05). Money is in cents. */
public record DailyMetrics(
		LocalDate date,
		long salesCount,
		long salesTotalCents,
		long wasteRecords,
		long wasteLines,
		long ordersCreated,
		long ordersPickedUp,
		long ordersPickedUpTotalCents,
		long ordersCancelled,
		long promotionsPublished) {

	public static DailyMetrics empty(LocalDate date) {
		return new DailyMetrics(date, 0, 0, 0, 0, 0, 0, 0, 0, 0);
	}

	public DailyMetrics plus(DailyMetrics other) {
		return new DailyMetrics(date,
				salesCount + other.salesCount,
				salesTotalCents + other.salesTotalCents,
				wasteRecords + other.wasteRecords,
				wasteLines + other.wasteLines,
				ordersCreated + other.ordersCreated,
				ordersPickedUp + other.ordersPickedUp,
				ordersPickedUpTotalCents + other.ordersPickedUpTotalCents,
				ordersCancelled + other.ordersCancelled,
				promotionsPublished + other.promotionsPublished);
	}
}
