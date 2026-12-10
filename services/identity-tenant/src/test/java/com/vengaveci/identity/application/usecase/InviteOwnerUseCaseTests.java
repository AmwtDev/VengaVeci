package com.vengaveci.identity.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

import com.vengaveci.identity.application.exception.OwnerProvisioningException;
import com.vengaveci.identity.application.exception.TenantNotFoundException;
import com.vengaveci.identity.application.port.out.KeycloakAdminPort;
import com.vengaveci.identity.application.port.out.KeycloakAdminPort.OwnerIdentity;
import com.vengaveci.identity.application.port.out.MembershipRepository;
import com.vengaveci.identity.application.port.out.TenantRepository;
import com.vengaveci.identity.domain.Membership;
import com.vengaveci.identity.domain.Tenant;

class InviteOwnerUseCaseTests {

	@Test
	void createsAnActiveOwnerMembershipAfterProvisioningInKeycloak() {
		Tenant tenant = Tenant.create("Tenant One");
		InMemoryMembershipRepository memberships = new InMemoryMembershipRepository();
		InviteOwnerUseCase useCase = new InviteOwnerUseCase(
				tenantRepository(tenant),
				memberships,
				new FakeKeycloakAdminPort());

		Membership created = useCase.execute(
				tenant.id(), new OwnerIdentity("owner@example.test", "Owner", "One"));

		assertEquals("keycloak-user-1", created.userId());
		assertEquals(tenant.id(), created.tenantId());
		assertEquals("OWNER", created.role().name());
		assertEquals("ACTIVE", created.status().name());
		assertEquals(created, memberships.savedMembership);
	}

	@Test
	void doesNotCallKeycloakWhenTenantDoesNotExist() {
		AtomicBoolean provisioned = new AtomicBoolean();
		KeycloakAdminPort keycloak = new FakeKeycloakAdminPort() {
			@Override
			public String createOwner(OwnerIdentity owner, UUID tenantId) {
				provisioned.set(true);
				return "keycloak-user-1";
			}
		};
		InviteOwnerUseCase useCase = new InviteOwnerUseCase(
				emptyTenantRepository(), new InMemoryMembershipRepository(), keycloak);

		assertThrows(TenantNotFoundException.class, () -> useCase.execute(
				UUID.randomUUID(), new OwnerIdentity("owner@example.test", "Owner", "One")));
		assertFalse(provisioned.get());
	}

	@Test
	void removesKeycloakUserWhenMembershipCannotBePersisted() {
		Tenant tenant = Tenant.create("Tenant One");
		AtomicBoolean removed = new AtomicBoolean();
		InviteOwnerUseCase useCase = new InviteOwnerUseCase(
				tenantRepository(tenant),
				new MembershipRepository() {
					@Override
					public Membership save(Membership membership) {
						throw new DataIntegrityViolationException("active membership conflict");
					}

					@Override
					public Optional<Membership> findActiveByUserIdAndTenantId(String userId, UUID tenantId) {
						return Optional.empty();
					}
				},
				new FakeKeycloakAdminPort() {
					@Override
					public void deleteUser(String userId) {
						removed.set(true);
					}
				});

		assertThrows(OwnerProvisioningException.class, () -> useCase.execute(
				tenant.id(), new OwnerIdentity("owner@example.test", "Owner", "One")));
		assertTrue(removed.get());
	}

	private static TenantRepository tenantRepository(Tenant tenant) {
		return new TenantRepository() {
			@Override
			public Tenant save(Tenant value) {
				return value;
			}

			@Override
			public boolean insertIfNameAvailable(Tenant value) {
				return true;
			}

			@Override
			public Optional<Tenant> findById(UUID tenantId) {
				return tenant.id().equals(tenantId) ? Optional.of(tenant) : Optional.empty();
			}
		};
	}

	private static TenantRepository emptyTenantRepository() {
		return new TenantRepository() {
			@Override
			public Tenant save(Tenant tenant) {
				return tenant;
			}

			@Override
			public boolean insertIfNameAvailable(Tenant tenant) {
				return true;
			}

			@Override
			public Optional<Tenant> findById(UUID tenantId) {
				return Optional.empty();
			}
		};
	}

	private static class InMemoryMembershipRepository implements MembershipRepository {
		private Membership savedMembership;

		@Override
		public Membership save(Membership membership) {
			savedMembership = membership;
			return membership;
		}

		@Override
		public Optional<Membership> findActiveByUserIdAndTenantId(String userId, UUID tenantId) {
			return Optional.ofNullable(savedMembership)
					.filter(membership -> membership.userId().equals(userId))
					.filter(membership -> membership.tenantId().equals(tenantId));
		}
	}

	private static class FakeKeycloakAdminPort implements KeycloakAdminPort {
		@Override
		public String createOwner(OwnerIdentity owner, UUID tenantId) {
			return "keycloak-user-1";
		}

		@Override
		public void deleteUser(String userId) {
		}
	}
}
