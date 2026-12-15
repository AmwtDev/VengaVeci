package com.vengaveci.identity.adapter.out.persistence;

import java.sql.Timestamp;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.vengaveci.identity.application.port.out.PlatformAuditRepository;
import com.vengaveci.identity.domain.PlatformAudit;

@Repository
public class PlatformAuditPersistenceAdapter implements PlatformAuditRepository {

	private final JdbcTemplate jdbcTemplate;

	public PlatformAuditPersistenceAdapter(JdbcTemplate jdbcTemplate) {
		this.jdbcTemplate = jdbcTemplate;
	}

	@Override
	public void insert(PlatformAudit audit) {
		jdbcTemplate.update("""
				INSERT INTO platform_audit (
					id, actor_subject, operation, target_id, justification, correlation_id, occurred_at
				) VALUES (?, ?, ?, ?, ?, ?, ?)
				""",
				audit.id(),
				audit.actorSubject(),
				audit.operation(),
				audit.targetId(),
				audit.justification(),
				audit.correlationId(),
				Timestamp.from(audit.occurredAt()));
	}
}
