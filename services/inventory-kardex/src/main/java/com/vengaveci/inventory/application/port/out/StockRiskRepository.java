package com.vengaveci.inventory.application.port.out;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import com.vengaveci.inventory.domain.SpoilageRiskPolicy.ProductStock;

/** Reads what the spoilage rule needs and records each signal once per lot and store day. */
public interface StockRiskRepository {

	/** Products of every tenant with stock in a lot that expires between today and the given day, inclusive. */
	List<ProductKey> findProductsWithLotsExpiring(LocalDate from, LocalDate until);

	/** The product's balance, its sales since the given instant, and its lots. */
	ProductStock loadProductStock(UUID tenantId, UUID productId, Instant salesSince);

	/** True when this is the first signal for the lot on that day; false when it was already sent. */
	boolean recordSignal(UUID tenantId, UUID lotId, LocalDate detectedOn, UUID eventId, Instant recordedAt);

	record ProductKey(UUID tenantId, UUID productId) {
	}
}
