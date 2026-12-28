package com.vengaveci.waste.domain;

import java.time.Instant;
import java.util.Set;
import java.util.UUID;

/**
 * Metadata of an evidence photograph of a waste record. The file itself lives in a private S3 bucket under
 * {@code objectKey}, which holds a random UUID so it cannot be guessed (01 Data Model by Service, section 3.6).
 */
public record Evidence(
		UUID id,
		UUID tenantId,
		UUID wasteId,
		String objectKey,
		String contentType,
		EvidenceStatus status,
		Long sizeBytes,
		Instant createdAt,
		Instant uploadedAt) {

	public static final Set<String> CONTENT_TYPES = Set.of("image/jpeg", "image/png", "image/webp");
	public static final long MAX_SIZE_BYTES = 10L * 1024 * 1024;
	public static final int MAX_PER_WASTE_RECORD = 5;

	public Evidence {
		if (id == null || tenantId == null || wasteId == null || objectKey == null || status == null
				|| createdAt == null || !CONTENT_TYPES.contains(contentType)) {
			throw new IllegalArgumentException("Evidence needs its ids, key, an image type, status, and time.");
		}
	}

	public static String objectKey(UUID tenantId, UUID wasteId, UUID randomPart) {
		return "evidence/" + tenantId + "/" + wasteId + "/" + randomPart;
	}
}
