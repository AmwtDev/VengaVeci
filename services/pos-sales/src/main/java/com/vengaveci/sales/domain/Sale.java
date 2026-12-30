package com.vengaveci.sales.domain;

import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/** A recorded POS sale. Sales are immutable once recorded. */
public record Sale(
		UUID id,
		UUID tenantId,
		UUID storeId,
		SaleStatus status,
		PaymentMethod paymentMethod,
		List<SaleLine> lines,
		long totalCents,
		String recordedBy,
		String correlationId,
		Instant clientOccurredAt,
		Instant occurredAt) {

	public Sale {
		Objects.requireNonNull(id, "id");
		Objects.requireNonNull(tenantId, "tenantId");
		Objects.requireNonNull(status, "status");
		Objects.requireNonNull(paymentMethod, "paymentMethod");
		Objects.requireNonNull(occurredAt, "occurredAt");
		lines = List.copyOf(lines);
		if (lines.isEmpty()) {
			throw new IllegalArgumentException("A sale has at least one line.");
		}
		if (totalCents != lines.stream().mapToLong(SaleLine::lineTotalCents).sum()) {
			throw new IllegalArgumentException("The total must be the sum of the lines.");
		}
	}
}
