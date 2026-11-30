package com.vengaveci.stores.adapter.out.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.stores.application.port.out.StoreRepository;
import com.vengaveci.stores.domain.Store;

@Repository
@Transactional
public class StorePersistenceAdapter implements StoreRepository {

	private final SpringDataStoreRepository repository;

	public StorePersistenceAdapter(SpringDataStoreRepository repository) {
		this.repository = repository;
	}

	@Override
	public Store save(Store store) {
		return repository.save(new StoreEntity(store)).toDomain();
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Store> findByTenantId(String tenantId) {
		return repository.findByTenantId(tenantId).map(StoreEntity::toDomain);
	}

	@Override
	@Transactional(readOnly = true)
	public Optional<Store> findByIdAndTenantId(UUID storeId, String tenantId) {
		return repository.findByIdAndTenantId(storeId, tenantId).map(StoreEntity::toDomain);
	}
}
