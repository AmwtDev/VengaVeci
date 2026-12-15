package com.vengaveci.identity.adapter.out.persistence;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import com.vengaveci.identity.application.port.out.TenantRepository;
import com.vengaveci.identity.domain.Tenant;

@Repository
public class TenantPersistenceAdapter implements TenantRepository {

	private final SpringDataTenantRepository repository;
	private final JdbcTemplate jdbcTemplate;

	public TenantPersistenceAdapter(
			SpringDataTenantRepository repository,
			JdbcTemplate jdbcTemplate) {
		this.repository = repository;
		this.jdbcTemplate = jdbcTemplate;
	}

	@Override
	public Tenant save(Tenant tenant) {
		return repository.save(new TenantEntity(tenant)).toDomain();
	}

	@Override
	public boolean insertIfNameAvailable(Tenant tenant) {
		return jdbcTemplate.update("""
				INSERT INTO tenant (id, name, status, created_at)
				VALUES (?, ?, ?, ?)
				ON CONFLICT (lower(btrim(name))) DO NOTHING
				""",
				tenant.id(),
				tenant.name(),
				tenant.status().name(),
				OffsetDateTime.ofInstant(tenant.createdAt(), ZoneOffset.UTC)) == 1;
	}

	@Override
	public Optional<Tenant> findById(UUID tenantId) {
		return repository.findById(tenantId).map(TenantEntity::toDomain);
	}
}
