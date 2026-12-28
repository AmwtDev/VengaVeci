package com.vengaveci.waste.application.usecase;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.waste.application.exception.EvidenceLimitReachedException;
import com.vengaveci.waste.application.exception.EvidenceNotFoundException;
import com.vengaveci.waste.application.exception.EvidenceNotUploadedException;
import com.vengaveci.waste.application.exception.EvidenceRejectedException;
import com.vengaveci.waste.application.exception.InvalidRequestException;
import com.vengaveci.waste.application.exception.WasteNotFoundException;
import com.vengaveci.waste.application.port.out.EvidenceRepository;
import com.vengaveci.waste.application.port.out.EvidenceStorage;
import com.vengaveci.waste.application.port.out.WasteRepository;
import com.vengaveci.waste.domain.Evidence;
import com.vengaveci.waste.domain.EvidenceStatus;

/**
 * Evidence photographs of waste (AM-68). The client gets a time-limited upload URL, puts the file straight into
 * the private bucket, and then confirms it; the service checks the stored object before accepting it. Files are
 * read back only through time-limited download URLs.
 */
@Service
public class EvidenceUseCase {

	private final WasteRepository waste;
	private final EvidenceRepository evidence;
	private final EvidenceStorage storage;
	private final Clock clock;
	private final Duration urlTtl;

	public EvidenceUseCase(WasteRepository waste, EvidenceRepository evidence, EvidenceStorage storage, Clock clock,
			@Value("${waste.evidence.url-ttl:5m}") Duration urlTtl) {
		this.waste = waste;
		this.evidence = evidence;
		this.storage = storage;
		this.clock = clock;
		this.urlTtl = urlTtl;
	}

	/** Registers a pending photograph and returns where to upload it. */
	@Transactional
	public UploadTicket requestUpload(UUID tenantId, UUID wasteId, String contentType, long sizeBytes) {
		requireWaste(tenantId, wasteId);
		if (!Evidence.CONTENT_TYPES.contains(contentType)) {
			throw new InvalidRequestException(List.of("contentType"));
		}
		if (sizeBytes < 1 || sizeBytes > Evidence.MAX_SIZE_BYTES) {
			throw new InvalidRequestException(List.of("sizeBytes"));
		}
		if (evidence.count(tenantId, wasteId) >= Evidence.MAX_PER_WASTE_RECORD) {
			throw new EvidenceLimitReachedException();
		}
		Evidence pending = new Evidence(UUID.randomUUID(), tenantId, wasteId,
				Evidence.objectKey(tenantId, wasteId, UUID.randomUUID()), contentType, EvidenceStatus.PENDING_UPLOAD,
				null, now(), null);
		evidence.insert(pending);
		return new UploadTicket(pending, storage.presignUpload(pending.objectKey(), contentType, urlTtl));
	}

	/**
	 * Accepts the uploaded file when it exists, is at most 10 MB, and has the declared type. A file that breaks
	 * those rules is deleted, so it can never be read back.
	 */
	@Transactional
	public Evidence confirm(UUID tenantId, UUID wasteId, UUID evidenceId) {
		requireWaste(tenantId, wasteId);
		Evidence found = evidence.find(tenantId, wasteId, evidenceId).orElseThrow(EvidenceNotFoundException::new);
		if (found.status() == EvidenceStatus.UPLOADED) {
			return found;
		}
		EvidenceStorage.StoredObject stored = storage.head(found.objectKey())
				.orElseThrow(EvidenceNotUploadedException::new);
		if (stored.sizeBytes() < 1 || stored.sizeBytes() > Evidence.MAX_SIZE_BYTES
				|| !found.contentType().equalsIgnoreCase(baseType(stored.contentType()))) {
			storage.delete(found.objectKey());
			throw new EvidenceRejectedException();
		}
		Instant uploadedAt = now();
		evidence.markUploaded(tenantId, evidenceId, stored.sizeBytes(), uploadedAt);
		return evidence.find(tenantId, wasteId, evidenceId).orElseThrow();
	}

	/** Every photograph of the record; uploaded ones come with a download URL. */
	@Transactional(readOnly = true)
	public List<Listed> list(UUID tenantId, UUID wasteId) {
		requireWaste(tenantId, wasteId);
		return evidence.list(tenantId, wasteId).stream()
				.map(item -> new Listed(item, item.status() == EvidenceStatus.UPLOADED
						? storage.presignDownload(item.objectKey(), urlTtl)
						: null))
				.toList();
	}

	private void requireWaste(UUID tenantId, UUID wasteId) {
		if (waste.find(tenantId, wasteId).isEmpty()) {
			throw new WasteNotFoundException();
		}
	}

	private Instant now() {
		return clock.instant().truncatedTo(ChronoUnit.MICROS);
	}

	private static String baseType(String contentType) {
		if (contentType == null) {
			return "";
		}
		int parameters = contentType.indexOf(';');
		return (parameters < 0 ? contentType : contentType.substring(0, parameters)).strip();
	}

	public record UploadTicket(Evidence evidence, EvidenceStorage.PresignedUrl upload) {
	}

	public record Listed(Evidence evidence, EvidenceStorage.PresignedUrl download) {
	}
}
