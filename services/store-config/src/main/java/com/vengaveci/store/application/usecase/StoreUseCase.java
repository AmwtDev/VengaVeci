package com.vengaveci.store.application.usecase;

import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.store.application.exception.StoreAccessDeniedException;
import com.vengaveci.store.application.exception.StoreNotFoundException;
import com.vengaveci.store.application.policy.StoreAccessPolicy;
import com.vengaveci.store.application.port.out.StoreRepository;
import com.vengaveci.store.domain.Store;
import com.vengaveci.store.domain.StoreOperation;
import com.vengaveci.store.domain.StorePatch;

@Service
public class StoreUseCase {

	private final StoreRepository storeRepository;

	public StoreUseCase(StoreRepository storeRepository) {
		this.storeRepository = storeRepository;
	}

	@Transactional
	public Store create(
			UUID tenantId,
			String commercialName,
			String city,
			String neighborhood,
			String openingHours,
			boolean pickupEnabled) {
		return storeRepository.save(Store.create(
				tenantId,
				commercialName,
				city,
				neighborhood,
				openingHours,
				pickupEnabled));
	}

	@Transactional(readOnly = true)
	public Store get(UUID storeId, UUID tenantId) {
		return storeForTenant(storeId, tenantId, StoreOperation.READ_STORE);
	}

	@Transactional
	public Store update(UUID storeId, UUID tenantId, StorePatch patch) {
		return storeRepository.save(
				storeForTenant(storeId, tenantId, StoreOperation.UPDATE_STORE).update(patch));
	}

	@Transactional
	public Store activate(UUID storeId, UUID tenantId) {
		return storeRepository.save(
				storeForTenant(storeId, tenantId, StoreOperation.ACTIVATE_STORE).activate());
	}

	private Store storeForTenant(UUID storeId, UUID tenantId, StoreOperation operation) {
		Store store = storeRepository.findById(storeId).orElseThrow(StoreNotFoundException::new);
		if (!StoreAccessPolicy.belongsToTenant(store, tenantId)) {
			throw new StoreAccessDeniedException(storeId, tenantId, store.tenantId(), operation);
		}
		return store;
	}
}
