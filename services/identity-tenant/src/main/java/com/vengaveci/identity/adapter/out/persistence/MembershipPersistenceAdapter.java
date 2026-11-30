package com.vengaveci.identity.adapter.out.persistence;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Repository;

import com.vengaveci.identity.application.port.out.MembershipRepository;
import com.vengaveci.identity.domain.Membership;
import com.vengaveci.identity.domain.MembershipStatus;

@Repository
public class MembershipPersistenceAdapter implements MembershipRepository {

	private final SpringDataMembershipRepository repository;

	public MembershipPersistenceAdapter(SpringDataMembershipRepository repository) {
		this.repository = repository;
	}

	@Override
	public Membership save(Membership membership) {
		return repository.save(new MembershipEntity(membership)).toDomain();
	}

	@Override
	public Optional<Membership> findActiveByUserIdAndTenantId(String userId, UUID tenantId) {
		return repository.findFirstByUserIdAndTenantIdAndStatus(
				userId, tenantId, MembershipStatus.ACTIVE).map(MembershipEntity::toDomain);
	}
}
