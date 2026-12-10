package com.vengaveci.store.adapter.out.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.store.application.port.out.StoreRepository;
import com.vengaveci.store.domain.Store;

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
	public Optional<Store> findById(UUID storeId) {
		return repository.findById(storeId).map(StoreEntity::toDomain);
	}
}
