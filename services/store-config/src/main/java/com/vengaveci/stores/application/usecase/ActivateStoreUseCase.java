package com.vengaveci.stores.application.usecase;

import java.util.UUID;

import org.springframework.stereotype.Service;

import com.vengaveci.stores.application.exception.StoreNotFoundException;
import com.vengaveci.stores.application.port.out.StoreRepository;
import com.vengaveci.stores.domain.Store;

@Service
public class ActivateStoreUseCase {

	private final StoreRepository storeRepository;

	public ActivateStoreUseCase(StoreRepository storeRepository) {
		this.storeRepository = storeRepository;
	}

	public Store execute(UUID storeId, String tenantId) {
		Store store = storeRepository.findByIdAndTenantId(storeId, tenantId)
				.orElseThrow(StoreNotFoundException::new);
		return storeRepository.save(store.activate());
	}
}
