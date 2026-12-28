package com.vengaveci.catalog.application.exception;

import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;

import com.vengaveci.catalog.domain.CatalogOperation;

/** The product exists but belongs to a tenant other than the caller's. */
public class ProductAccessDeniedException extends AccessDeniedException {

	private final UUID productId;
	private final UUID tokenTenantId;
	private final UUID resourceTenantId;
	private final CatalogOperation operation;

	public ProductAccessDeniedException(
			UUID productId,
			UUID tokenTenantId,
			UUID resourceTenantId,
			CatalogOperation operation) {
		super("The caller's role or tenant does not allow the operation.");
		this.productId = productId;
		this.tokenTenantId = tokenTenantId;
		this.resourceTenantId = resourceTenantId;
		this.operation = operation;
	}

	public UUID productId() {
		return productId;
	}

	public UUID tokenTenantId() {
		return tokenTenantId;
	}

	public UUID resourceTenantId() {
		return resourceTenantId;
	}

	public CatalogOperation operation() {
		return operation;
	}
}
