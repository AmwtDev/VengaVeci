package com.vengaveci.identity.adapter.out.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.data.jpa.repository.JpaRepository;

import com.vengaveci.identity.domain.MembershipStatus;

public interface SpringDataMembershipRepository extends JpaRepository<MembershipEntity, UUID> {

	Optional<MembershipEntity> findFirstByUserIdAndTenantIdAndStatus(
			String userId, UUID tenantId, MembershipStatus status);
}
