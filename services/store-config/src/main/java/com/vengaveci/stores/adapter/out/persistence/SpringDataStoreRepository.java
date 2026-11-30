package com.vengaveci.stores.adapter.out.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

interface SpringDataStoreRepository extends JpaRepository<StoreEntity, UUID> {

	Optional<StoreEntity> findByTenantId(String tenantId);

	Optional<StoreEntity> findByIdAndTenantId(UUID id, String tenantId);
}
