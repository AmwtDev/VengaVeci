package com.vengaveci.sales.application.port.out;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.vengaveci.sales.domain.Sale;
import com.vengaveci.sales.domain.SalePage;

public interface SalesRepository {

	/**
	 * Stores the sale, its idempotency record, and its outbox event in one transaction. Returns false, storing
	 * nothing, when the tenant already has an idempotency record with this key.
	 */
	boolean save(Sale sale, String idempotencyKey, String requestHash, Map<String, Object> outboxEnvelope);

	Optional<IdempotencyRecord> findIdempotencyRecord(UUID tenantId, String idempotencyKey);

	Optional<Sale> findSale(UUID tenantId, UUID saleId);

	/** Newest first. after is the last sale ID of the previous page, or null for the first page. */
	SalePage findSales(UUID tenantId, UUID after, int limit);

	record IdempotencyRecord(UUID saleId, String requestHash) {
	}
}
