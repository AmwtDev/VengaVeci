package com.vengaveci.identity.application.usecase;

import org.springframework.stereotype.Service;

import com.vengaveci.identity.application.port.out.TenantRepository;
import com.vengaveci.identity.domain.Tenant;

@Service
public class CreateTenantUseCase {

	private final TenantRepository tenantRepository;

	public CreateTenantUseCase(TenantRepository tenantRepository) {
		this.tenantRepository = tenantRepository;
	}

	public Tenant execute(String name) {
		return tenantRepository.save(Tenant.create(name));
	}
}
