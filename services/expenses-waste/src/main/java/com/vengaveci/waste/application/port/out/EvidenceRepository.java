package com.vengaveci.waste.application.port.out;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.vengaveci.waste.domain.Evidence;

public interface EvidenceRepository {

	void insert(Evidence evidence);

	Optional<Evidence> find(UUID tenantId, UUID wasteId, UUID evidenceId);

	/** Oldest first. */
	List<Evidence> list(UUID tenantId, UUID wasteId);

	int count(UUID tenantId, UUID wasteId);

	/** Returns false when the evidence was already marked uploaded. */
	boolean markUploaded(UUID tenantId, UUID evidenceId, long sizeBytes, Instant uploadedAt);
}
