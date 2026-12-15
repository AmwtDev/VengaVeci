package com.vengaveci.identity.application.port.out;

import java.util.Optional;
import java.util.UUID;

import com.vengaveci.identity.domain.Tenant;

public interface TenantRepository {

	Tenant save(Tenant tenant);

	boolean insertIfNameAvailable(Tenant tenant);

	Optional<Tenant> findById(UUID tenantId);
}
