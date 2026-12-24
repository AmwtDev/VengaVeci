package com.vengaveci.identity.application.usecase;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.identity.application.port.out.PlatformAuditRepository;
import com.vengaveci.identity.domain.PlatformAudit;

@Service
public class RecordRejectedTenantAttemptUseCase {

	private final PlatformAuditRepository auditRepository;

	public RecordRejectedTenantAttemptUseCase(PlatformAuditRepository auditRepository) {
		this.auditRepository = auditRepository;
	}

	@Transactional(propagation = Propagation.REQUIRES_NEW)
	public void execute(String actorSubject, String correlationId) {
		auditRepository.insert(new PlatformAudit(
				UUID.randomUUID(),
				actorSubject,
				"CREATE_TENANT",
				UUID.randomUUID(),
				null,
				correlationId,
				Instant.now()));
	}
}
