package com.vengaveci.store.application.exception;

import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;

import com.vengaveci.store.domain.StoreOperation;

/** The store exists but belongs to a tenant other than the caller's. */
public class StoreAccessDeniedException extends AccessDeniedException {

	private final UUID storeId;
	private final UUID tokenTenantId;
	private final UUID resourceTenantId;
	private final StoreOperation operation;

	public StoreAccessDeniedException(
			UUID storeId,
			UUID tokenTenantId,
			UUID resourceTenantId,
			StoreOperation operation) {
		super("The caller's role or tenant does not allow the operation.");
		this.storeId = storeId;
		this.tokenTenantId = tokenTenantId;
		this.resourceTenantId = resourceTenantId;
		this.operation = operation;
	}

	public UUID storeId() {
		return storeId;
	}

	public UUID tokenTenantId() {
		return tokenTenantId;
	}

	public UUID resourceTenantId() {
		return resourceTenantId;
	}

	public StoreOperation operation() {
		return operation;
	}
}
