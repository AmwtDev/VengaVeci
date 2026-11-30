package com.vengaveci.identity.adapter.out.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Repository;

import com.vengaveci.identity.application.port.out.TenantRepository;
import com.vengaveci.identity.domain.Tenant;

@Repository
public class TenantPersistenceAdapter implements TenantRepository {

	private final SpringDataTenantRepository repository;

	public TenantPersistenceAdapter(SpringDataTenantRepository repository) {
		this.repository = repository;
	}

	@Override
	public Tenant save(Tenant tenant) {
		return repository.save(new TenantEntity(tenant)).toDomain();
	}

	@Override
	public Optional<Tenant> findById(UUID tenantId) {
		return repository.findById(tenantId).map(TenantEntity::toDomain);
	}
}
