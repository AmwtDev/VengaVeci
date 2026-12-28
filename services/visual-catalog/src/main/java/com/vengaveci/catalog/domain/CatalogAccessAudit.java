package com.vengaveci.catalog.domain;

import java.time.Instant;
import java.util.UUID;

/** A rejected attempt to reach another tenant's product. It carries no product content. */
public record CatalogAccessAudit(
		UUID id,
		String actorSubject,
		UUID tokenTenantId,
		UUID resourceTenantId,
		UUID productId,
		CatalogOperation operation,
		String correlationId,
		Instant occurredAt) {
}
