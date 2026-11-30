package com.vengaveci.stores.application.usecase;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;

import com.vengaveci.stores.application.exception.StoreNotFoundException;
import com.vengaveci.stores.application.port.out.StoreRepository;
import com.vengaveci.stores.domain.OpeningHour;
import com.vengaveci.stores.domain.Store;

@Service
public class UpdateStoreUseCase {

	private final StoreRepository storeRepository;

	public UpdateStoreUseCase(StoreRepository storeRepository) {
		this.storeRepository = storeRepository;
	}

	public Store execute(
			UUID storeId,
			String tenantId,
			String commercialName,
			String city,
			String neighborhood,
			List<OpeningHour> openingHours,
			boolean pickupEnabled) {
		Store store = storeRepository.findByIdAndTenantId(storeId, tenantId)
				.orElseThrow(StoreNotFoundException::new);
		return storeRepository.save(store.update(
				commercialName,
				city,
				neighborhood,
				openingHours,
				pickupEnabled));
	}
}
