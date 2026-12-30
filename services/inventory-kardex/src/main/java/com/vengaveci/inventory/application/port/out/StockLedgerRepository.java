package com.vengaveci.inventory.application.port.out;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.vengaveci.inventory.domain.Balance;
import com.vengaveci.inventory.domain.Movement;
import com.vengaveci.inventory.domain.MovementType;
import com.vengaveci.inventory.domain.ReceiptLine;
import com.vengaveci.inventory.domain.StockReceipt;

public interface StockLedgerRepository {

	/** Stored request hash of a receipt with this key, if the tenant already used it. */
	record ExistingReceipt(UUID receiptId, String requestHash) {
	}

	/**
	 * Inserts the receipt header. Returns false, inserting nothing, when the tenant already has a receipt with
	 * the same idempotency key; a concurrent insert with the same key waits for the first one to finish.
	 */
	boolean insertReceipt(
			UUID receiptId,
			UUID tenantId,
			String idempotencyKey,
			String requestHash,
			String supplierReference,
			Instant receivedAt,
			String recordedBy,
			String correlationId,
			Instant createdAt);

	Optional<ExistingReceipt> findReceiptByKey(UUID tenantId, String idempotencyKey);

	/**
	 * Inserts the lot and its RECEIPT movement, and raises the product's balance, in the caller's transaction.
	 * Returns the balance right after the movement.
	 */
	BigDecimal receiveLot(
			UUID tenantId,
			UUID receiptId,
			UUID lotId,
			int lineNumber,
			ReceiptLine line,
			Instant receivedAt,
			String correlationId);

	Optional<StockReceipt> findReceipt(UUID tenantId, UUID receiptId);

	/**
	 * Records that an event was applied, in the caller's transaction. Returns false, recording nothing, when the
	 * event was already applied; a concurrent delivery of the same event waits for the first one to finish.
	 */
	boolean markEventProcessed(UUID eventId, UUID tenantId, String eventType, Instant processedAt);

	/**
	 * Inserts a movement without a lot (SALE, WASTE, ADJUSTMENT) and moves the balance by {@code quantityDelta},
	 * in the caller's transaction. The balance may go below zero. Returns the balance right after the movement.
	 */
	BigDecimal applyMovement(
			UUID tenantId,
			UUID productId,
			MovementType type,
			BigDecimal quantityDelta,
			String referenceType,
			String referenceId,
			Instant occurredAt,
			String correlationId);

	/** Writes an event envelope to the outbox in the caller's transaction (ADR-005). */
	void insertOutboxEvent(UUID tenantId, Map<String, Object> envelope);

	/** Movements of one product of one tenant, newest first, with a sequence below {@code before} if given. */
	List<Movement> findMovements(UUID tenantId, UUID productId, Long before, int limit);

	Optional<Balance> findBalance(UUID tenantId, UUID productId);

	/** Balances of the tenant; all of them, up to {@code limit}, when {@code productIds} is empty. */
	List<Balance> findBalances(UUID tenantId, Collection<UUID> productIds, int limit);
}
