package com.vengaveci.waste.domain;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** A waste (merma) record with one or more items. Immutable once recorded; Inventory applies it as WASTE movements. */
public record WasteRecord(
		UUID id,
		UUID tenantId,
		UUID storeId,
		Instant occurredAt,
		String note,
		String recordedBy,
		Instant createdAt,
		List<WasteItem> items) {

	public static final int MAX_ITEMS = 100;

	public WasteRecord {
		if (id == null || tenantId == null || occurredAt == null || createdAt == null || items == null
				|| items.isEmpty() || items.size() > MAX_ITEMS) {
			throw new IllegalArgumentException("A waste record needs its id, tenant, times, and 1 to 100 items.");
		}
		items = List.copyOf(items);
	}
}
