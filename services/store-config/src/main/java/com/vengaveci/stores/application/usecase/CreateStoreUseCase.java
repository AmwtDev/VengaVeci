package com.vengaveci.stores.application.usecase;

import java.util.List;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

import com.vengaveci.stores.application.exception.StoreAlreadyExistsException;
import com.vengaveci.stores.application.port.out.StoreRepository;
import com.vengaveci.stores.domain.OpeningHour;
import com.vengaveci.stores.domain.Store;

@Service
public class CreateStoreUseCase {

	private final StoreRepository storeRepository;

	public CreateStoreUseCase(StoreRepository storeRepository) {
		this.storeRepository = storeRepository;
	}

	public Store execute(
			String ownerId,
			String tenantId,
			String commercialName,
			String city,
			String neighborhood,
			List<OpeningHour> openingHours,
			boolean pickupEnabled) {
		if (storeRepository.findByTenantId(tenantId).isPresent()) {
			throw new StoreAlreadyExistsException();
		}
		try {
			return storeRepository.save(Store.create(
					ownerId,
					tenantId,
					commercialName,
					city,
					neighborhood,
					openingHours,
					pickupEnabled));
		} catch (DataIntegrityViolationException exception) {
			throw new StoreAlreadyExistsException(exception);
		}
	}
}
