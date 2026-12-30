package com.vengaveci.catalog.adapter.out.persistence;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.vengaveci.catalog.application.port.out.CatalogAccessAuditRepository;
import com.vengaveci.catalog.domain.CatalogAccessAudit;

@Repository
public class CatalogAccessAuditPersistenceAdapter implements CatalogAccessAuditRepository {

	private final JdbcTemplate jdbcTemplate;

	public CatalogAccessAuditPersistenceAdapter(JdbcTemplate jdbcTemplate) {
		this.jdbcTemplate = jdbcTemplate;
	}

	@Override
	public void insert(CatalogAccessAudit audit) {
		jdbcTemplate.update("""
				INSERT INTO catalog_access_audit (
					id, actor_subject, token_tenant_id, resource_tenant_id,
					product_id, operation, correlation_id, occurred_at
				) VALUES (?, ?, ?, ?, ?, ?, ?, ?)
				""",
				audit.id(),
				audit.actorSubject(),
				audit.tokenTenantId(),
				audit.resourceTenantId(),
				audit.productId(),
				audit.operation().name(),
				audit.correlationId(),
				OffsetDateTime.ofInstant(audit.occurredAt(), ZoneOffset.UTC));
	}
}
