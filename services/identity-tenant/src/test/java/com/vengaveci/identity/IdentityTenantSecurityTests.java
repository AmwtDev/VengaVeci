package com.vengaveci.identity;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.vengaveci.identity.adapter.in.web.ApiErrorResponseWriter;
import com.vengaveci.identity.adapter.in.web.ApiExceptionHandler;
import com.vengaveci.identity.adapter.in.web.IdentityTenantController;
import com.vengaveci.identity.adapter.in.web.TenantAccess;
import com.vengaveci.identity.application.usecase.CreateTenantUseCase;
import com.vengaveci.identity.application.usecase.RecordRejectedTenantAttemptUseCase;
import com.vengaveci.identity.domain.Tenant;

@WebMvcTest(
		value = IdentityTenantController.class,
		properties = {
				"spring.cloud.config.enabled=false",
				"spring.cloud.discovery.enabled=false",
				"eureka.client.enabled=false",
				"CONFIG_SERVER_URL="
		})
@Import({
		IdentitySecurityConfiguration.class,
		TenantAccess.class,
		ApiErrorResponseWriter.class,
		ApiExceptionHandler.class
})
class IdentityTenantSecurityTests {

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private JwtDecoder jwtDecoder;

	@MockitoBean
	private CreateTenantUseCase createTenant;

	@MockitoBean
	private RecordRejectedTenantAttemptUseCase recordRejectedAttempt;

	@Test
	void createsTenantForAdminSaasWithoutTenantClaim() throws Exception {
		Tenant tenant = Tenant.create("Tienda Centro");
		when(createTenant.execute("Tienda Centro", "admin-subject", "corr-admin"))
				.thenReturn(new CreateTenantUseCase.Result(tenant, true));

		mockMvc.perform(post("/api/v1/tenants")
						.with(jwt()
								.jwt(token -> token.subject("admin-subject"))
								.authorities(new SimpleGrantedAuthority("ROLE_ADMIN_SAAS")))
						.header("X-Correlation-Id", "corr-admin")
						.contentType("application/json")
						.content("""
								{"name":"Tienda Centro","ownerEmail":"owner@example.com"}
								"""))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.tenantId").value(tenant.id().toString()))
				.andExpect(jsonPath("$.name").value("Tienda Centro"))
				.andExpect(jsonPath("$.status").value("ACTIVE"))
				.andExpect(jsonPath("$.id").doesNotExist());

		verify(createTenant).execute("Tienda Centro", "admin-subject", "corr-admin");
	}

	@Test
	void returnsSharedUnauthorizedResponseWithoutToken() throws Exception {
		mockMvc.perform(post("/api/v1/tenants")
						.contentType("application/json")
						.content("""
								{"name":"Tienda Centro","ownerEmail":"owner@example.com"}
								"""))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
				.andExpect(jsonPath("$.message").value("Authentication is required."))
				.andExpect(jsonPath("$.details").isArray())
				.andExpect(jsonPath("$.correlationId").isNotEmpty())
				.andExpect(jsonPath("$.timestamp").isNotEmpty());

		verify(recordRejectedAttempt).execute(eq("anonymous"), anyString());
	}

	@Test
	void forbidsOwnerAndRecordsRejectedAttempt() throws Exception {
		mockMvc.perform(post("/api/v1/tenants")
						.with(jwt()
								.authorities(new SimpleGrantedAuthority("ROLE_OWNER")))
						.header("X-Correlation-Id", "corr-owner")
						.contentType("application/json")
						.content("""
								{"name":"Tienda Centro","ownerEmail":"owner@example.com"}
								"""))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"))
				.andExpect(jsonPath("$.details").isArray())
				.andExpect(jsonPath("$.correlationId").value("corr-owner"));

		verify(recordRejectedAttempt).execute(anyString(), eq("corr-owner"));
	}

	@Test
	void reportsNameFieldForOneCharacterValidationError() throws Exception {
		mockMvc.perform(post("/api/v1/tenants")
						.with(jwt().authorities(new SimpleGrantedAuthority("ROLE_ADMIN_SAAS")))
						.header("X-Correlation-Id", "corr-invalid")
						.contentType("application/json")
						.content("""
								{"name":"A","ownerEmail":"owner@example.com"}
								"""))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
				.andExpect(jsonPath("$.details[0]").value("name"))
				.andExpect(jsonPath("$.correlationId").value("corr-invalid"));

		verify(recordRejectedAttempt).execute(anyString(), eq("corr-invalid"));
	}
}
