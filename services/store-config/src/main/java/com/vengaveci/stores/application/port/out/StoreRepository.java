package com.vengaveci.stores.application.port.out;

import java.util.Optional;
import java.util.UUID;

import com.vengaveci.stores.domain.Store;

public interface StoreRepository {

	Store save(Store store);

	Optional<Store> findByTenantId(String tenantId);

	Optional<Store> findByIdAndTenantId(UUID storeId, String tenantId);
}
