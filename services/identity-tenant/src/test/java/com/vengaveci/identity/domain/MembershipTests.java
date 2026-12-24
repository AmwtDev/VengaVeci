package com.vengaveci.identity.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.UUID;

import org.junit.jupiter.api.Test;

class MembershipTests {

	@Test
	void createsAnActiveOwnerMembership() {
		UUID tenantId = UUID.randomUUID();

		Membership membership = Membership.activeOwner("keycloak-user-1", tenantId);

		assertEquals("keycloak-user-1", membership.userId());
		assertEquals(tenantId, membership.tenantId());
		assertEquals(MembershipRole.OWNER, membership.role());
		assertEquals(MembershipStatus.ACTIVE, membership.status());
	}

	@Test
	void rejectsMissingKeycloakUserId() {
		assertThrows(IllegalArgumentException.class,
				() -> Membership.activeOwner(" ", UUID.randomUUID()));
	}

	@Test
	void rejectsMissingTenantId() {
		assertThrows(IllegalArgumentException.class,
				() -> Membership.activeOwner("keycloak-user-1", null));
	}
}
