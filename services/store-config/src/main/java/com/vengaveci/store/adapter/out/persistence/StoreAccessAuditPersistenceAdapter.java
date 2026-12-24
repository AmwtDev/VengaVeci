package com.vengaveci.store.adapter.out.persistence;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.vengaveci.store.application.port.out.StoreAccessAuditRepository;
import com.vengaveci.store.domain.StoreAccessAudit;

@Repository
public class StoreAccessAuditPersistenceAdapter implements StoreAccessAuditRepository {

	private final JdbcTemplate jdbcTemplate;

	public StoreAccessAuditPersistenceAdapter(JdbcTemplate jdbcTemplate) {
		this.jdbcTemplate = jdbcTemplate;
	}

	@Override
	public void insert(StoreAccessAudit audit) {
		jdbcTemplate.update("""
				INSERT INTO store_access_audit (
					id, actor_subject, token_tenant_id, resource_tenant_id,
					store_id, operation, correlation_id, occurred_at
				) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
				""",
				audit.id(),
				audit.actorSubject(),
				audit.tokenTenantId(),
				audit.resourceTenantId(),
				audit.storeId(),
				audit.operation().name(),
				audit.correlationId(),
				OffsetDateTime.ofInstant(audit.occurredAt(), ZoneOffset.UTC));
	}
}
