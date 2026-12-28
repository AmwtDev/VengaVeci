package com.vengaveci.catalog.application.usecase;

import java.time.Instant;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.catalog.application.exception.ProductAccessDeniedException;
import com.vengaveci.catalog.application.port.out.CatalogAccessAuditRepository;
import com.vengaveci.catalog.domain.CatalogAccessAudit;

@Service
public class RecordRejectedCatalogAccessUseCase {

	private final CatalogAccessAuditRepository auditRepository;

	public RecordRejectedCatalogAccessUseCase(CatalogAccessAuditRepository auditRepository) {
		this.auditRepository = auditRepository;
	}

	/** Call this after the rejected operation's transaction has ended, so its rollback keeps the record. */
	@Transactional
	public void execute(ProductAccessDeniedException rejection, String actorSubject, String correlationId) {
		auditRepository.insert(new CatalogAccessAudit(
				UUID.randomUUID(),
				actorSubject,
				rejection.tokenTenantId(),
				rejection.resourceTenantId(),
				rejection.productId(),
				rejection.operation(),
				correlationId,
				Instant.now()));
	}
}
