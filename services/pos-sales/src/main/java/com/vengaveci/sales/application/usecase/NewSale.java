package com.vengaveci.sales.application.usecase;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.vengaveci.sales.domain.PaymentMethod;

public record NewSale(UUID storeId, PaymentMethod paymentMethod, Instant clientOccurredAt, List<Line> lines) {

	public NewSale {
		lines = List.copyOf(lines);
	}

	/** clientUnitPriceCents is what the POS showed; it is checked against the catalog and never trusted. */
	public record Line(UUID productId, BigDecimal quantity, long clientUnitPriceCents) {
	}
}
