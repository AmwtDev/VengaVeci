package com.vengaveci.store.application.usecase;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.store.application.exception.StoreAccessDeniedException;
import com.vengaveci.store.application.port.out.StoreAccessAuditRepository;
import com.vengaveci.store.domain.StoreAccessAudit;

@Service
public class RecordRejectedStoreAccessUseCase {

	private final StoreAccessAuditRepository auditRepository;

	public RecordRejectedStoreAccessUseCase(StoreAccessAuditRepository auditRepository) {
		this.auditRepository = auditRepository;
	}

	/** Call this after the rejected operation's transaction has ended, so its rollback keeps the record. */
	@Transactional
	public void execute(StoreAccessDeniedException rejection, String actorSubject, String correlationId) {
		auditRepository.insert(new StoreAccessAudit(
				UUID.randomUUID(),
				actorSubject,
				rejection.tokenTenantId(),
				rejection.resourceTenantId(),
				rejection.storeId(),
				rejection.operation(),
				correlationId,
				Instant.now()));
	}
}
