package com.vengaveci.identity;

import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.vengaveci.identity.adapter.in.web.IdentityTenantController;
import com.vengaveci.identity.adapter.in.web.TenantAccess;
import com.vengaveci.identity.application.exception.OwnerProvisioningException;
import com.vengaveci.identity.application.port.out.KeycloakAdminPort.OwnerIdentity;
import com.vengaveci.identity.application.usecase.CreateTenantUseCase;
import com.vengaveci.identity.application.usecase.GetCurrentIdentityUseCase;
import com.vengaveci.identity.application.usecase.GetTenantUseCase;
import com.vengaveci.identity.application.usecase.InviteOwnerUseCase;
import com.vengaveci.identity.domain.Tenant;

@WebMvcTest(IdentityTenantController.class)
@Import({IdentitySecurityConfiguration.class, TenantAccess.class})
class IdentityTenantSecurityTests {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private JwtDecoder jwtDecoder;

	@MockitoBean
	private CreateTenantUseCase createTenant;

	@MockitoBean
	private InviteOwnerUseCase inviteOwner;

	@MockitoBean
	private GetTenantUseCase getTenant;

	@MockitoBean
	private GetCurrentIdentityUseCase getCurrentIdentity;

	@Test
	void rejectsRequestsWithoutBearerAuthentication() throws Exception {
		mockMvc.perform(get("/api/v1/auth/me"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void forbidsTenantCreationWithoutAdminSaasRole() throws Exception {
		mockMvc.perform(post("/api/v1/tenants")
						.with(jwt().authorities(new SimpleGrantedAuthority("ROLE_OWNER")))
						.contentType("application/json")
						.content("{\"name\":\"New tenant\"}"))
				.andExpect(status().isForbidden());
	}

	@Test
	void forbidsCrossTenantReadsBeforeLookingUpTenant() throws Exception {
		UUID tokenTenant = UUID.randomUUID();
		UUID requestedTenant = UUID.randomUUID();

		mockMvc.perform(get("/api/v1/tenants/{tenantId}", requestedTenant)
						.with(jwt().jwt(jwt -> jwt.claim("tenant_id", tokenTenant.toString()))))
				.andExpect(status().isForbidden());

		verify(getTenant, never()).execute(eq(requestedTenant));
	}

	@Test
	void allowsTenantMemberToReadItsOwnTenant() throws Exception {
		UUID tenantId = UUID.randomUUID();
		when(getTenant.execute(tenantId)).thenReturn(Tenant.create("Tenant One"));

		mockMvc.perform(get("/api/v1/tenants/{tenantId}", tenantId)
						.with(jwt().jwt(jwt -> jwt.claim("tenant_id", tenantId.toString()))))
				.andExpect(status().isOk());

		verify(getTenant).execute(tenantId);
	}

	@Test
	void allowsAdminSaasToReadAnyTenant() throws Exception {
		UUID tenantId = UUID.randomUUID();
		when(getTenant.execute(tenantId)).thenReturn(Tenant.create("Tenant One"));

		mockMvc.perform(get("/api/v1/tenants/{tenantId}", tenantId)
						.with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN_SAAS"))
								.jwt(jwt -> jwt.claim("tenant_id", UUID.randomUUID().toString()))))
				.andExpect(status().isOk());

		verify(getTenant).execute(tenantId);
	}

	@Test
	void hidesWhetherOwnerAccountAlreadyExistsWhenKeycloakRejectsProvisioning() throws Exception {
		UUID tenantId = UUID.randomUUID();
		when(inviteOwner.execute(eq(tenantId), any(OwnerIdentity.class)))
				.thenThrow(new OwnerProvisioningException());

		mockMvc.perform(post("/api/v1/tenants/{tenantId}/owner-invitations", tenantId)
						.with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN_SAAS")))
						.contentType("application/json")
						.content("{\"email\":\"owner@example.test\",\"firstName\":\"Owner\",\"lastName\":\"One\"}"))
				.andExpect(status().isBadGateway())
				.andExpect(jsonPath("$.message").value("Owner provisioning could not be completed."));
	}
}
