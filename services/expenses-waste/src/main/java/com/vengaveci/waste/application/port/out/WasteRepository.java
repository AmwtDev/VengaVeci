package com.vengaveci.waste.application.port.out;

import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.vengaveci.waste.domain.Page;
import com.vengaveci.waste.domain.WasteRecord;

public interface WasteRepository {

	/** Returns false, and stores nothing, when the tenant already used the idempotency key. */
	boolean insert(WasteRecord record, String idempotencyKey, String requestHash, String correlationId);

	Optional<Existing> findByKey(UUID tenantId, String idempotencyKey);

	Optional<WasteRecord> find(UUID tenantId, UUID wasteId);

	/** Records whose occurrence is in [from, to), newest first. Either bound may be null. */
	Page<WasteRecord> list(UUID tenantId, Instant from, Instant to, Long cursor, int limit);

	void insertOutboxEvent(UUID tenantId, Map<String, Object> envelope);

	record Existing(UUID wasteId, String requestHash) {
	}
}
