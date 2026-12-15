package com.vengaveci.identity.domain;

import java.time.Instant;
import java.util.UUID;

public record PlatformAudit(
		UUID id,
		String actorSubject,
		String operation,
		UUID targetId,
		String justification,
		String correlationId,
		Instant occurredAt) {
}
