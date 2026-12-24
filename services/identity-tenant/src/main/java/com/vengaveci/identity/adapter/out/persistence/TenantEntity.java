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
@Table(name = "tenant")
public class TenantEntity {

	@Id
	private UUID id;

	@Column(nullable = false, length = 100)
	private String name;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private TenantStatus status;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	protected TenantEntity() {
	}

	TenantEntity(Tenant tenant) {
		this.id = tenant.id();
		this.name = tenant.name();
		this.status = tenant.status();
		this.createdAt = tenant.createdAt();
	}

	Tenant toDomain() {
		return new Tenant(id, name, status, createdAt);
	}

	public UUID getId() {
		return id;
	}
}
