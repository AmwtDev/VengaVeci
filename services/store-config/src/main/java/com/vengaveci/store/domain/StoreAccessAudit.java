package com.vengaveci.store.domain;

import java.time.Instant;
import java.util.UUID;

/** A rejected cross-tenant attempt. It identifies the store but never carries its content. */
public record StoreAccessAudit(
		UUID id,
		String actorSubject,
		UUID tokenTenantId,
		UUID resourceTenantId,
		UUID storeId,
		StoreOperation operation,
		String correlationId,
		Instant occurredAt) {
}
