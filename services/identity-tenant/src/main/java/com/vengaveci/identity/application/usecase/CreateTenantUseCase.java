package com.vengaveci.identity.application.usecase;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.identity.application.exception.InvalidTenantNameException;
import com.vengaveci.identity.application.port.out.PlatformAuditRepository;
import com.vengaveci.identity.application.port.out.TenantRepository;
import com.vengaveci.identity.domain.PlatformAudit;
import com.vengaveci.identity.domain.Tenant;
import com.vengaveci.identity.domain.TenantName;

@Service
public class CreateTenantUseCase {

	private final TenantRepository tenantRepository;
	private final PlatformAuditRepository auditRepository;

	public CreateTenantUseCase(
			TenantRepository tenantRepository,
			PlatformAuditRepository auditRepository) {
		this.tenantRepository = tenantRepository;
		this.auditRepository = auditRepository;
	}

	@Transactional
	public Result execute(String name, String actorSubject, String correlationId) {
		TenantName tenantName;
		try {
			tenantName = new TenantName(name);
		} catch (IllegalArgumentException exception) {
			throw new InvalidTenantNameException();
		}

		Tenant tenant = Tenant.create(tenantName.value());
		boolean created = tenantRepository.insertIfNameAvailable(tenant);
		auditRepository.insert(new PlatformAudit(
				UUID.randomUUID(),
				actorSubject,
				"CREATE_TENANT",
				tenant.id(),
				null,
				correlationId,
				Instant.now()));
		return new Result(tenant, created);
	}

	public record Result(Tenant tenant, boolean created) {
	}
}
