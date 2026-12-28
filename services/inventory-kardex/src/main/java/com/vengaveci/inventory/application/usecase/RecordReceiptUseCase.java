package com.vengaveci.inventory.application.usecase;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.inventory.application.exception.IdempotencyKeyReusedException;
import com.vengaveci.inventory.application.exception.InvalidRequestException;
import com.vengaveci.inventory.application.port.out.StockLedgerRepository;
import com.vengaveci.inventory.domain.ReceiptLine;
import com.vengaveci.inventory.domain.ReceivedLot;
import com.vengaveci.inventory.domain.StockReceipt;

@Service
public class RecordReceiptUseCase {

	public static final String EVENT_TYPE = "StockReceived.v1";
	public static final String PRODUCER = "inventory-kardex";
	private static final Duration ALLOWED_CLOCK_SKEW = Duration.ofMinutes(5);

	private final StockLedgerRepository ledger;
	private final Clock clock;

	public RecordReceiptUseCase(StockLedgerRepository ledger, Clock clock) {
		this.ledger = ledger;
		this.clock = clock;
	}

	/**
	 * Records each line as a lot with a RECEIPT movement, raises the balances, and writes StockReceived.v1 to the
	 * outbox, all in one transaction. With an idempotency key, a repeated request returns the first receipt.
	 */
	@Transactional
	public ReceiptResult record(
			UUID tenantId,
			String actorSubject,
			String correlationId,
			String idempotencyKey,
			NewReceipt request) {
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		if (request.receivedAt() != null && request.receivedAt().isAfter(now.plus(ALLOWED_CLOCK_SKEW))) {
			throw new InvalidRequestException(List.of("receivedAt"));
		}
		Instant receivedAt = request.receivedAt() == null
				? now
				: request.receivedAt().truncatedTo(ChronoUnit.MICROS);
		String requestHash = requestHash(request);
		UUID receiptId = UUID.randomUUID();

		boolean inserted = ledger.insertReceipt(
				receiptId,
				tenantId,
				idempotencyKey,
				requestHash,
				request.supplierReference(),
				receivedAt,
				actorSubject,
				correlationId,
				now);
		if (!inserted) {
			StockLedgerRepository.ExistingReceipt existing = ledger.findReceiptByKey(tenantId, idempotencyKey)
					.orElseThrow(() -> new IllegalStateException("The conflicting receipt is not visible."));
			if (!existing.requestHash().equals(requestHash)) {
				throw new IdempotencyKeyReusedException();
			}
			return new ReceiptResult(
					ledger.findReceipt(tenantId, existing.receiptId()).orElseThrow(), true);
		}

		// Raise balances in product order, so two receipts for the same products never wait on each other in a cycle.
		List<Integer> order = new ArrayList<>();
		for (int index = 0; index < request.lines().size(); index++) {
			order.add(index);
		}
		order.sort(Comparator.comparing(index -> request.lines().get(index).productId()));

		ReceivedLot[] lots = new ReceivedLot[request.lines().size()];
		for (int index : order) {
			ReceiptLine line = request.lines().get(index);
			UUID lotId = UUID.randomUUID();
			BigDecimal balanceAfter = ledger.receiveLot(
					tenantId, receiptId, lotId, index + 1, line, receivedAt, correlationId);
			lots[index] = new ReceivedLot(
					lotId,
					index + 1,
					line.productId(),
					line.quantity(),
					line.unitCostCents(),
					line.expiresOn(),
					balanceAfter);
		}
		StockReceipt receipt = new StockReceipt(
				receiptId, tenantId, request.supplierReference(), receivedAt, now, List.of(lots));
		ledger.insertOutboxEvent(tenantId, stockReceivedEnvelope(receipt, correlationId));
		return new ReceiptResult(receipt, false);
	}

	/** Envelope of 03 Event Catalog, section 4. Quantities travel as decimal strings to keep them exact. */
	static Map<String, Object> stockReceivedEnvelope(StockReceipt receipt, String correlationId) {
		List<Map<String, Object>> lines = new ArrayList<>();
		for (ReceivedLot lot : receipt.lots()) {
			Map<String, Object> line = new LinkedHashMap<>();
			line.put("lotId", lot.lotId().toString());
			line.put("productId", lot.productId().toString());
			line.put("quantity", lot.quantity().toPlainString());
			line.put("unitCostCents", lot.unitCostCents());
			line.put("expiresOn", lot.expiresOn() == null ? null : lot.expiresOn().toString());
			lines.add(line);
		}
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("receiptId", receipt.id().toString());
		payload.put("receivedAt", receipt.receivedAt().toString());
		payload.put("lines", lines);

		Map<String, Object> envelope = new LinkedHashMap<>();
		envelope.put("eventId", UUID.randomUUID().toString());
		envelope.put("eventType", EVENT_TYPE);
		envelope.put("schemaVersion", 1);
		envelope.put("occurredAt", receipt.createdAt().toString());
		envelope.put("tenantId", receipt.tenantId().toString());
		envelope.put("aggregateType", "StockReceipt");
		envelope.put("aggregateId", receipt.id().toString());
		envelope.put("correlationId", correlationId);
		envelope.put("causationId", null);
		envelope.put("producer", PRODUCER);
		envelope.put("payload", payload);
		return envelope;
	}

	static String requestHash(NewReceipt request) {
		StringBuilder canonical = new StringBuilder()
				.append(nullToEmpty(request.supplierReference())).append('\n')
				.append(request.receivedAt() == null ? "" : request.receivedAt().truncatedTo(ChronoUnit.MICROS))
				.append('\n');
		for (ReceiptLine line : request.lines()) {
			canonical.append(line.productId()).append('|')
					.append(line.quantity().toPlainString()).append('|')
					.append(line.unitCostCents()).append('|')
					.append(line.expiresOn() == null ? "" : line.expiresOn()).append('\n');
		}
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256")
					.digest(canonical.toString().getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available.", exception);
		}
	}

	private static String nullToEmpty(String value) {
		return value == null ? "" : value;
	}
}
