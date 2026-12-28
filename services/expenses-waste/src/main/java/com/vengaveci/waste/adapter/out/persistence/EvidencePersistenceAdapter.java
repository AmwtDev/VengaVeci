package com.vengaveci.waste.adapter.out.persistence;

import static com.vengaveci.waste.adapter.out.persistence.Sql.utc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.vengaveci.waste.application.port.out.EvidenceRepository;
import com.vengaveci.waste.domain.Evidence;
import com.vengaveci.waste.domain.EvidenceStatus;

/** Every statement filters or writes tenant_id; callers pass the tenant from the verified token only. */
@Repository
public class EvidencePersistenceAdapter implements EvidenceRepository {

	private static final String COLUMNS = """
			id, tenant_id, waste_record_id, object_key, content_type, status, size_bytes, created_at, uploaded_at""";

	private final JdbcTemplate jdbc;

	public EvidencePersistenceAdapter(JdbcTemplate jdbc) {
		this.jdbc = jdbc;
	}

	@Override
	public void insert(Evidence evidence) {
		jdbc.update("""
				INSERT INTO evidence_object (
					id, tenant_id, waste_record_id, object_key, content_type, status, size_bytes, created_at,
					uploaded_at
				) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)
				""",
				evidence.id(),
				evidence.tenantId(),
				evidence.wasteId(),
				evidence.objectKey(),
				evidence.contentType(),
				evidence.status().name(),
				evidence.sizeBytes(),
				utc(evidence.createdAt()),
				utc(evidence.uploadedAt()));
	}

	@Override
	public Optional<Evidence> find(UUID tenantId, UUID wasteId, UUID evidenceId) {
		return jdbc.query(
				"SELECT " + COLUMNS + " FROM evidence_object WHERE tenant_id = ? AND waste_record_id = ? AND id = ?",
				(row, index) -> evidence(row),
				tenantId,
				wasteId,
				evidenceId).stream().findFirst();
	}

	@Override
	public List<Evidence> list(UUID tenantId, UUID wasteId) {
		return jdbc.query(
				"SELECT " + COLUMNS + " FROM evidence_object WHERE tenant_id = ? AND waste_record_id = ?"
						+ " ORDER BY created_at, id",
				(row, index) -> evidence(row),
				tenantId,
				wasteId);
	}

	@Override
	public int count(UUID tenantId, UUID wasteId) {
		Integer count = jdbc.queryForObject(
				"SELECT count(*) FROM evidence_object WHERE tenant_id = ? AND waste_record_id = ?",
				Integer.class,
				tenantId,
				wasteId);
		return count == null ? 0 : count;
	}

	@Override
	public boolean markUploaded(UUID tenantId, UUID evidenceId, long sizeBytes, Instant uploadedAt) {
		return jdbc.update("""
				UPDATE evidence_object SET status = 'UPLOADED', size_bytes = ?, uploaded_at = ?
				WHERE tenant_id = ? AND id = ? AND status = 'PENDING_UPLOAD'
				""",
				sizeBytes,
				utc(uploadedAt),
				tenantId,
				evidenceId) == 1;
	}

	private static Evidence evidence(ResultSet row) throws SQLException {
		OffsetDateTime uploadedAt = row.getObject("uploaded_at", OffsetDateTime.class);
		return new Evidence(
				row.getObject("id", UUID.class),
				row.getObject("tenant_id", UUID.class),
				row.getObject("waste_record_id", UUID.class),
				row.getString("object_key"),
				row.getString("content_type"),
				EvidenceStatus.valueOf(row.getString("status")),
				(Long) row.getObject("size_bytes", Long.class),
				row.getObject("created_at", OffsetDateTime.class).toInstant(),
				uploadedAt == null ? null : uploadedAt.toInstant());
	}
}
