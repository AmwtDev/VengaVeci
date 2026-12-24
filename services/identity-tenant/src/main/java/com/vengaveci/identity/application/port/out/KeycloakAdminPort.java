package com.vengaveci.identity.application.port.out;

import java.util.UUID;

public interface KeycloakAdminPort {

	String createOwner(OwnerIdentity owner, UUID tenantId);

	void deleteUser(String userId);

	record OwnerIdentity(String email, String firstName, String lastName) {
	}
}
