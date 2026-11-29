package com.vengaveci.identity.application.usecase;

import java.util.UUID;

import org.springframework.stereotype.Service;

import com.vengaveci.identity.application.exception.TenantNotFoundException;
import com.vengaveci.identity.application.port.out.TenantRepository;
import com.vengaveci.identity.domain.Tenant;

@Service
public class GetTenantUseCase {

	private final TenantRepository tenantRepository;

	public GetTenantUseCase(TenantRepository tenantRepository) {
		this.tenantRepository = tenantRepository;
	}

	public Tenant execute(UUID tenantId) {
		return tenantRepository.findById(tenantId)
				.orElseThrow(() -> new TenantNotFoundException(tenantId));
	}
}
