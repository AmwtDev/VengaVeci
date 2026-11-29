package com.vengaveci.identity.application.usecase;

import java.util.UUID;

import org.springframework.stereotype.Service;

import com.vengaveci.identity.application.exception.ActiveMembershipNotFoundException;
import com.vengaveci.identity.application.port.out.MembershipRepository;
import com.vengaveci.identity.domain.Membership;

@Service
public class GetCurrentIdentityUseCase {

	private final MembershipRepository membershipRepository;

	public GetCurrentIdentityUseCase(MembershipRepository membershipRepository) {
		this.membershipRepository = membershipRepository;
	}

	public Membership execute(String userId, UUID tenantId) {
		return membershipRepository.findActiveByUserIdAndTenantId(userId, tenantId)
				.orElseThrow(ActiveMembershipNotFoundException::new);
	}
}
