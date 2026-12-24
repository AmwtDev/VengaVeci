package com.vengaveci.identity.application.usecase;

import java.util.UUID;

import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import com.vengaveci.identity.application.exception.OwnerProvisioningException;
import com.vengaveci.identity.application.exception.TenantNotFoundException;
import com.vengaveci.identity.application.port.out.KeycloakAdminPort;
import com.vengaveci.identity.application.port.out.KeycloakAdminPort.OwnerIdentity;
import com.vengaveci.identity.application.port.out.MembershipRepository;
import com.vengaveci.identity.application.port.out.TenantRepository;
import com.vengaveci.identity.domain.Membership;

@Service
public class InviteOwnerUseCase {

	private final TenantRepository tenantRepository;
	private final MembershipRepository membershipRepository;
	private final KeycloakAdminPort keycloakAdmin;

	public InviteOwnerUseCase(
			TenantRepository tenantRepository,
			MembershipRepository membershipRepository,
			KeycloakAdminPort keycloakAdmin) {
		this.tenantRepository = tenantRepository;
		this.membershipRepository = membershipRepository;
		this.keycloakAdmin = keycloakAdmin;
	}

	public Membership execute(UUID tenantId, OwnerIdentity owner) {
		if (tenantRepository.findById(tenantId).isEmpty()) {
			throw new TenantNotFoundException(tenantId);
		}

		String userId = keycloakAdmin.createOwner(owner, tenantId);
		Membership membership = Membership.activeOwner(userId, tenantId);
		try {
			return membershipRepository.save(membership);
		} catch (DataAccessException exception) {
			try {
				keycloakAdmin.deleteUser(userId);
			} catch (RuntimeException cleanupFailure) {
				exception.addSuppressed(cleanupFailure);
			}
			throw new OwnerProvisioningException(exception);
		}
	}
}
