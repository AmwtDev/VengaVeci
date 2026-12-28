package com.vengaveci.inventory.application.usecase;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.vengaveci.inventory.application.port.out.StockLedgerRepository;
import com.vengaveci.inventory.domain.Balance;
import com.vengaveci.inventory.domain.Movement;
import com.vengaveci.inventory.domain.MovementType;
import com.vengaveci.inventory.domain.Quantities;
import com.vengaveci.inventory.domain.ReceiptLine;
import com.vengaveci.inventory.domain.ReceivedLot;
import com.vengaveci.inventory.domain.StockReceipt;

/** Ledger fake for use-case tests: same tenant filtering and ordering as the PostgreSQL adapter. */
class InMemoryStockLedger implements StockLedgerRepository {

	record Header(UUID tenantId, String key, String hash, String supplierReference, Instant receivedAt,
			Instant createdAt) {
	}

	final Map<UUID, Header> receipts = new HashMap<>();
	final Map<UUID, List<ReceivedLot>> lots = new HashMap<>();
	final List<Movement> movements = new ArrayList<>();
	final List<UUID> receiveOrder = new ArrayList<>();
	final Map<String, Balance> balances = new HashMap<>();
	final List<Map<String, Object>> outbox = new ArrayList<>();
	private long sequence;

	@Override
	public boolean insertReceipt(UUID receiptId, UUID tenantId, String idempotencyKey, String requestHash,
			String supplierReference, Instant receivedAt, String recordedBy, String correlationId,
			Instant createdAt) {
		if (idempotencyKey != null && findReceiptByKey(tenantId, idempotencyKey).isPresent()) {
			return false;
		}
		receipts.put(receiptId, new Header(tenantId, idempotencyKey, requestHash, supplierReference, receivedAt,
				createdAt));
		lots.put(receiptId, new ArrayList<>());
		return true;
	}

	@Override
	public Optional<ExistingReceipt> findReceiptByKey(UUID tenantId, String idempotencyKey) {
		return receipts.entrySet().stream()
				.filter(entry -> entry.getValue().tenantId().equals(tenantId)
						&& idempotencyKey.equals(entry.getValue().key()))
				.map(entry -> new ExistingReceipt(entry.getKey(), entry.getValue().hash()))
				.findFirst();
	}

	@Override
	public BigDecimal receiveLot(UUID tenantId, UUID receiptId, UUID lotId, int lineNumber, ReceiptLine line,
			Instant receivedAt, String correlationId) {
		receiveOrder.add(line.productId());
		String key = tenantId + "/" + line.productId();
		BigDecimal onHand = Optional.ofNullable(balances.get(key)).map(Balance::onHand)
				.orElse(Quantities.normalize(BigDecimal.ZERO)).add(line.quantity());
		balances.put(key, new Balance(line.productId(), onHand, Instant.now()));
		movements.add(new Movement(++sequence, UUID.randomUUID(), line.productId(), lotId, MovementType.RECEIPT,
				line.quantity(), onHand, line.unitCostCents(), "STOCK_RECEIPT", receiptId.toString(), receivedAt));
		movementTenants.put(sequence, tenantId);
		lots.get(receiptId).add(new ReceivedLot(lotId, lineNumber, line.productId(), line.quantity(),
				line.unitCostCents(), line.expiresOn(), onHand));
		return onHand;
	}

	final java.util.Set<UUID> processedEvents = new java.util.HashSet<>();

	@Override
	public boolean markEventProcessed(UUID eventId, UUID tenantId, String eventType, Instant processedAt) {
		return processedEvents.add(eventId);
	}

	@Override
	public BigDecimal applyMovement(UUID tenantId, UUID productId, MovementType type, BigDecimal quantityDelta,
			String referenceType, String referenceId, Instant occurredAt, String correlationId) {
		receiveOrder.add(productId);
		String key = tenantId + "/" + productId;
		BigDecimal onHand = Optional.ofNullable(balances.get(key)).map(Balance::onHand)
				.orElse(Quantities.normalize(BigDecimal.ZERO)).add(quantityDelta);
		balances.put(key, new Balance(productId, onHand, Instant.now()));
		movements.add(new Movement(++sequence, UUID.randomUUID(), productId, null, type, quantityDelta, onHand, null,
				referenceType, referenceId, occurredAt));
		movementTenants.put(sequence, tenantId);
		return onHand;
	}

	private final Map<Long, UUID> movementTenants = new HashMap<>();

	@Override
	public Optional<StockReceipt> findReceipt(UUID tenantId, UUID receiptId) {
		Header header = receipts.get(receiptId);
		if (header == null || !header.tenantId().equals(tenantId)) {
			return Optional.empty();
		}
		List<ReceivedLot> sorted = new ArrayList<>(lots.get(receiptId));
		sorted.sort(Comparator.comparingInt(ReceivedLot::lineNumber));
		return Optional.of(new StockReceipt(receiptId, tenantId, header.supplierReference(), header.receivedAt(),
				header.createdAt(), sorted));
	}

	@Override
	public void insertOutboxEvent(UUID tenantId, Map<String, Object> envelope) {
		outbox.add(envelope);
	}

	@Override
	public List<Movement> findMovements(UUID tenantId, UUID productId, Long before, int limit) {
		return movements.stream()
				.filter(movement -> movementTenants.get(movement.sequence()).equals(tenantId))
				.filter(movement -> movement.productId().equals(productId))
				.filter(movement -> before == null || movement.sequence() < before)
				.sorted(Comparator.comparingLong(Movement::sequence).reversed())
				.limit(limit)
				.toList();
	}

	@Override
	public Optional<Balance> findBalance(UUID tenantId, UUID productId) {
		return Optional.ofNullable(balances.get(tenantId + "/" + productId));
	}

	@Override
	public List<Balance> findBalances(UUID tenantId, Collection<UUID> productIds, int limit) {
		return balances.entrySet().stream()
				.filter(entry -> entry.getKey().startsWith(tenantId + "/"))
				.map(Map.Entry::getValue)
				.filter(balance -> productIds.isEmpty() || productIds.contains(balance.productId()))
				.limit(limit)
				.toList();
	}
}
