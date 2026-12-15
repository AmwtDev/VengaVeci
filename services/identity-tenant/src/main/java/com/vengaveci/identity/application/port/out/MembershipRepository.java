package com.vengaveci.identity.application.port.out;

import java.util.Optional;
import java.util.UUID;

import com.vengaveci.identity.domain.Membership;

public interface MembershipRepository {

	Membership save(Membership membership);

	Optional<Membership> findActiveByUserIdAndTenantId(String userId, UUID tenantId);
}
