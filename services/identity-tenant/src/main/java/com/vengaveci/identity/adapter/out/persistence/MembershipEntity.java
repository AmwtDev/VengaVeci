package com.vengaveci.identity.adapter.out.persistence;

import java.time.Instant;
import java.util.UUID;

import com.vengaveci.identity.domain.Membership;
import com.vengaveci.identity.domain.MembershipRole;
import com.vengaveci.identity.domain.MembershipStatus;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

@Entity
@Table(name = "memberships")
public class MembershipEntity {

	@Id
	private UUID id;

	@Column(name = "user_id", nullable = false, length = 255)
	private String userId;

	@Column(name = "tenant_id", nullable = false)
	private UUID tenantId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private MembershipRole role;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private MembershipStatus status;

	@Column(name = "created_at", nullable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	protected MembershipEntity() {
	}

	MembershipEntity(Membership membership) {
		this.id = membership.id();
		this.userId = membership.userId();
		this.tenantId = membership.tenantId();
		this.role = membership.role();
		this.status = membership.status();
		this.createdAt = membership.createdAt();
		this.updatedAt = membership.updatedAt();
	}

	Membership toDomain() {
		return new Membership(id, userId, tenantId, role, status, createdAt, updatedAt);
	}

	public UUID getId() {
		return id;
	}

	public String getUserId() {
		return userId;
	}

	public UUID getTenantId() {
		return tenantId;
	}

	public MembershipStatus getStatus() {
		return status;
	}
}
