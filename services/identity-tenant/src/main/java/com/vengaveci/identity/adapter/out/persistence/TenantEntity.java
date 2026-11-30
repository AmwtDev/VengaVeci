package com.vengaveci.identity.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;

import com.vengaveci.identity.domain.Tenant;
import com.vengaveci.identity.domain.TenantStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "tenants")
public class TenantEntity {

	@Id
	private UUID id;

	@Column(nullable = false, length = 120)
	private String name;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private TenantStatus status;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected TenantEntity() {
	}

	TenantEntity(Tenant tenant) {
		this.id = tenant.id();
		this.name = tenant.name();
		this.status = tenant.status();
		this.createdAt = tenant.createdAt();
		this.updatedAt = tenant.updatedAt();
	}

	Tenant toDomain() {
		return new Tenant(id, name, status, createdAt, updatedAt);
	}

	public UUID getId() {
		return id;
	}
}
