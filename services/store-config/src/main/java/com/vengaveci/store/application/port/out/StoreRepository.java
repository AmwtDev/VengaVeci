package com.vengaveci.store.application.port.out;

import java.util.Optional;
import java.util.UUID;

import com.vengaveci.store.domain.Store;

public interface StoreRepository {

	Store save(Store store);

	Optional<Store> findById(UUID storeId);
}
