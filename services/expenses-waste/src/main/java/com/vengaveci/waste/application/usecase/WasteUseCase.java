package com.vengaveci.waste.application.usecase;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.waste.application.exception.IdempotencyKeyReusedException;
import com.vengaveci.waste.application.exception.InvalidRequestException;
import com.vengaveci.waste.application.exception.WasteNotFoundException;
import com.vengaveci.waste.application.port.out.WasteRepository;
import com.vengaveci.waste.domain.Page;
import com.vengaveci.waste.domain.Quantities;
import com.vengaveci.waste.domain.WasteItem;
import com.vengaveci.waste.domain.WasteRecord;

@Service
public class WasteUseCase {

	public static final String EVENT_TYPE = "WasteRecorded.v1";
	public static final String PRODUCER = "expenses-waste";
	private static final Duration ALLOWED_CLOCK_SKEW = Duration.ofMinutes(5);

	private final WasteRepository waste;
	private final Clock clock;

	public WasteUseCase(WasteRepository waste, Clock clock) {
		this.waste = waste;
		this.clock = clock;
	}

	/**
	 * Records the waste and writes WasteRecorded.v1 to the outbox in the same transaction (ADR-005). With an
	 * idempotency key, a repeated request returns the first record and writes no second event.
	 */
	@Transactional
	public Recorded<WasteRecord> record(UUID tenantId, String actorSubject, String correlationId,
			String idempotencyKey, NewWaste request) {
		Instant now = clock.instant().truncatedTo(ChronoUnit.MICROS);
		if (request.occurredAt() != null && request.occurredAt().isAfter(now.plus(ALLOWED_CLOCK_SKEW))) {
			throw new InvalidRequestException(List.of("occurredAt"));
		}
		Instant occurredAt = request.occurredAt() == null ? now : request.occurredAt().truncatedTo(ChronoUnit.MICROS);
		List<WasteItem> items = new ArrayList<>();
		for (int index = 0; index < request.items().size(); index++) {
			NewWaste.Item item = request.items().get(index);
			if (!Quantities.valid(item.quantity())) {
				throw new InvalidRequestException(List.of("items[" + index + "].quantity"));
			}
			items.add(new WasteItem(index + 1, item.productId(), item.quantity(), item.reason()));
		}
		WasteRecord record = new WasteRecord(UUID.randomUUID(), tenantId, request.storeId(), occurredAt,
				request.note(), actorSubject, now, items);
		String hash = requestHash(request);
		if (waste.insert(record, idempotencyKey, hash, correlationId)) {
			waste.insertOutboxEvent(tenantId, wasteRecordedEnvelope(record, correlationId));
			return new Recorded<>(record, false);
		}
		WasteRepository.Existing existing = waste.findByKey(tenantId, idempotencyKey)
				.orElseThrow(() -> new IllegalStateException("The conflicting waste record is not visible."));
		if (!existing.requestHash().equals(hash)) {
			throw new IdempotencyKeyReusedException();
		}
		return new Recorded<>(waste.find(tenantId, existing.wasteId()).orElseThrow(), true);
	}

	@Transactional(readOnly = true)
	public WasteRecord get(UUID tenantId, UUID wasteId) {
		return waste.find(tenantId, wasteId).orElseThrow(WasteNotFoundException::new);
	}

	/** Records that occurred on the store's calendar days from and to, both included. */
	@Transactional(readOnly = true)
	public Page<WasteRecord> list(UUID tenantId, LocalDate from, LocalDate to, Long cursor, int limit) {
		if (from != null && to != null && from.isAfter(to)) {
			throw new InvalidRequestException(List.of("from"));
		}
		Instant start = from == null ? null : from.atStartOfDay(ExpenseUseCase.STORE_ZONE).toInstant();
		Instant end = to == null ? null : to.plusDays(1).atStartOfDay(ExpenseUseCase.STORE_ZONE).toInstant();
		return waste.list(tenantId, start, end, cursor, limit);
	}

	/** Envelope of 03 Event Catalog, section 4. Quantities travel as decimal strings to keep them exact. */
	static Map<String, Object> wasteRecordedEnvelope(WasteRecord record, String correlationId) {
		List<Map<String, Object>> items = new ArrayList<>();
		for (WasteItem item : record.items()) {
			Map<String, Object> line = new LinkedHashMap<>();
			line.put("lineNumber", item.lineNumber());
			line.put("productId", item.productId().toString());
			line.put("quantity", item.quantity().toPlainString());
			line.put("reason", item.reason().name());
			items.add(line);
		}
		Map<String, Object> payload = new LinkedHashMap<>();
		payload.put("wasteId", record.id().toString());
		payload.put("storeId", record.storeId() == null ? null : record.storeId().toString());
		payload.put("occurredAt", record.occurredAt().toString());
		payload.put("items", items);

		Map<String, Object> envelope = new LinkedHashMap<>();
		envelope.put("eventId", UUID.randomUUID().toString());
		envelope.put("eventType", EVENT_TYPE);
		envelope.put("schemaVersion", 1);
		envelope.put("occurredAt", record.createdAt().toString());
		envelope.put("tenantId", record.tenantId().toString());
		envelope.put("aggregateType", "WasteRecord");
		envelope.put("aggregateId", record.id().toString());
		envelope.put("correlationId", correlationId);
		envelope.put("causationId", null);
		envelope.put("producer", PRODUCER);
		envelope.put("payload", payload);
		return envelope;
	}

	static String requestHash(NewWaste request) {
		StringBuilder canonical = new StringBuilder()
				.append(RequestHash.text(request.storeId())).append('\n')
				.append(request.occurredAt() == null ? "" : request.occurredAt().truncatedTo(ChronoUnit.MICROS))
				.append('\n')
				.append(RequestHash.text(request.note())).append('\n');
		for (NewWaste.Item item : request.items()) {
			canonical.append(item.productId()).append('|')
					.append(item.quantity().stripTrailingZeros().toPlainString()).append('|')
					.append(item.reason()).append('\n');
		}
		return RequestHash.of(canonical.toString());
	}
}
