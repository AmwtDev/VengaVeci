package com.vengaveci.waste.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.vengaveci.waste.application.exception.EvidenceLimitReachedException;
import com.vengaveci.waste.application.exception.EvidenceNotUploadedException;
import com.vengaveci.waste.application.exception.EvidenceRejectedException;
import com.vengaveci.waste.application.exception.InvalidRequestException;
import com.vengaveci.waste.application.exception.WasteNotFoundException;
import com.vengaveci.waste.application.port.out.EvidenceRepository;
import com.vengaveci.waste.application.port.out.EvidenceStorage;
import com.vengaveci.waste.domain.Evidence;
import com.vengaveci.waste.domain.EvidenceStatus;
import com.vengaveci.waste.domain.WasteReason;
import com.vengaveci.waste.domain.WasteRecord;

class EvidenceUseCaseTests {

	private static final Instant NOW = Instant.parse("2026-12-28T21:00:00Z");
	private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);
	private static final UUID TENANT_A = UUID.randomUUID();
	private static final UUID TENANT_B = UUID.randomUUID();

	private final InMemoryStore.Waste waste = new InMemoryStore.Waste();
	private final FakeEvidence evidence = new FakeEvidence();
	private final FakeStorage storage = new FakeStorage();
	private final EvidenceUseCase useCase =
			new EvidenceUseCase(waste, evidence, storage, CLOCK, Duration.ofMinutes(5));

	private UUID wasteOf(UUID tenantId) {
		WasteRecord record = new WasteUseCase(waste, CLOCK).record(tenantId, "owner", "c", null,
				new NewWaste(null, null, null, List.of(
						new NewWaste.Item(UUID.randomUUID(), BigDecimal.ONE, WasteReason.DAMAGED)))).value();
		return record.id();
	}

	@Test
	void uploadUrlConfirmAndDownloadUrl() {
		UUID wasteId = wasteOf(TENANT_A);
		EvidenceUseCase.UploadTicket ticket = useCase.requestUpload(TENANT_A, wasteId, "image/jpeg", 2048);
		Evidence pending = ticket.evidence();
		assertEquals(EvidenceStatus.PENDING_UPLOAD, pending.status());
		assertTrue(pending.objectKey().startsWith("evidence/" + TENANT_A + "/" + wasteId + "/"));
		assertEquals("PUT " + pending.objectKey() + " image/jpeg", ticket.upload().url());
		assertEquals(NOW.plusSeconds(300), ticket.upload().expiresAt());
		assertNull(useCase.list(TENANT_A, wasteId).get(0).download());

		assertThrows(EvidenceNotUploadedException.class, () -> useCase.confirm(TENANT_A, wasteId, pending.id()));
		storage.objects.put(pending.objectKey(), new EvidenceStorage.StoredObject(2048, "image/jpeg"));
		Evidence uploaded = useCase.confirm(TENANT_A, wasteId, pending.id());
		assertEquals(EvidenceStatus.UPLOADED, uploaded.status());
		assertEquals(2048L, uploaded.sizeBytes());
		assertEquals(NOW, uploaded.uploadedAt());
		assertEquals(uploaded, useCase.confirm(TENANT_A, wasteId, pending.id()));

		EvidenceUseCase.Listed listed = useCase.list(TENANT_A, wasteId).get(0);
		assertNotNull(listed.download());
		assertEquals("GET " + pending.objectKey(), listed.download().url());
	}

	@Test
	void aFileOfAnotherTypeOrTooLargeIsRemoved() {
		UUID wasteId = wasteOf(TENANT_A);
		Evidence wrongType = useCase.requestUpload(TENANT_A, wasteId, "image/png", 10).evidence();
		storage.objects.put(wrongType.objectKey(), new EvidenceStorage.StoredObject(10, "text/html"));
		assertThrows(EvidenceRejectedException.class, () -> useCase.confirm(TENANT_A, wasteId, wrongType.id()));
		assertEquals(List.of(wrongType.objectKey()), storage.deleted);

		Evidence tooLarge = useCase.requestUpload(TENANT_A, wasteId, "image/png", 10).evidence();
		storage.objects.put(tooLarge.objectKey(),
				new EvidenceStorage.StoredObject(Evidence.MAX_SIZE_BYTES + 1, "image/png; charset=binary"));
		assertThrows(EvidenceRejectedException.class, () -> useCase.confirm(TENANT_A, wasteId, tooLarge.id()));
		assertEquals(2, storage.deleted.size());
	}

	@Test
	void rulesOnTypeSizeCountAndTenant() {
		UUID wasteId = wasteOf(TENANT_A);
		assertEquals(List.of("contentType"), assertThrows(InvalidRequestException.class,
				() -> useCase.requestUpload(TENANT_A, wasteId, "image/gif", 10)).fields());
		assertEquals(List.of("sizeBytes"), assertThrows(InvalidRequestException.class,
				() -> useCase.requestUpload(TENANT_A, wasteId, "image/png", Evidence.MAX_SIZE_BYTES + 1)).fields());
		for (int index = 0; index < Evidence.MAX_PER_WASTE_RECORD; index++) {
			useCase.requestUpload(TENANT_A, wasteId, "image/webp", 10);
		}
		assertThrows(EvidenceLimitReachedException.class,
				() -> useCase.requestUpload(TENANT_A, wasteId, "image/webp", 10));
		assertThrows(WasteNotFoundException.class, () -> useCase.requestUpload(TENANT_B, wasteId, "image/png", 10));
		assertThrows(WasteNotFoundException.class, () -> useCase.list(TENANT_B, wasteId));
	}

	private static final class FakeStorage implements EvidenceStorage {

		private final Map<String, StoredObject> objects = new HashMap<>();
		private final List<String> deleted = new ArrayList<>();

		@Override
		public PresignedUrl presignUpload(String objectKey, String contentType, Duration ttl) {
			return new PresignedUrl("PUT " + objectKey + " " + contentType, CLOCK.instant().plus(ttl),
					Map.of("Content-Type", contentType));
		}

		@Override
		public PresignedUrl presignDownload(String objectKey, Duration ttl) {
			return new PresignedUrl("GET " + objectKey, CLOCK.instant().plus(ttl), Map.of());
		}

		@Override
		public Optional<StoredObject> head(String objectKey) {
			return Optional.ofNullable(objects.get(objectKey));
		}

		@Override
		public void delete(String objectKey) {
			objects.remove(objectKey);
			deleted.add(objectKey);
		}
	}

	private static final class FakeEvidence implements EvidenceRepository {

		private final Map<UUID, Evidence> items = new java.util.LinkedHashMap<>();

		@Override
		public void insert(Evidence evidence) {
			items.put(evidence.id(), evidence);
		}

		@Override
		public Optional<Evidence> find(UUID tenantId, UUID wasteId, UUID evidenceId) {
			return Optional.ofNullable(items.get(evidenceId))
					.filter(item -> item.tenantId().equals(tenantId) && item.wasteId().equals(wasteId));
		}

		@Override
		public List<Evidence> list(UUID tenantId, UUID wasteId) {
			return items.values().stream()
					.filter(item -> item.tenantId().equals(tenantId) && item.wasteId().equals(wasteId))
					.toList();
		}

		@Override
		public int count(UUID tenantId, UUID wasteId) {
			return list(tenantId, wasteId).size();
		}

		@Override
		public boolean markUploaded(UUID tenantId, UUID evidenceId, long sizeBytes, Instant uploadedAt) {
			Evidence item = items.get(evidenceId);
			if (item == null || !item.tenantId().equals(tenantId) || item.status() == EvidenceStatus.UPLOADED) {
				return false;
			}
			items.put(evidenceId, new Evidence(item.id(), item.tenantId(), item.wasteId(), item.objectKey(),
					item.contentType(), EvidenceStatus.UPLOADED, sizeBytes, item.createdAt(), uploadedAt));
			return true;
		}
	}
}
