package com.vengaveci.store;

import static org.mockito.ArgumentMatchers.any;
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
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.vengaveci.store.adapter.in.web.ApiErrorResponseWriter;
import com.vengaveci.store.adapter.in.web.ApiExceptionHandler;
import com.vengaveci.store.adapter.in.web.StoreController;
import com.vengaveci.store.application.usecase.StoreUseCase;
import com.vengaveci.store.domain.Store;

@WebMvcTest(
		value = StoreController.class,
		properties = {
				"spring.cloud.config.enabled=false",
				"spring.cloud.discovery.enabled=false",
				"eureka.client.enabled=false",
				"spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost/realms/vengaveci",
				"spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost/realms/vengaveci/certs"
		})
@Import({StoreSecurityConfiguration.class, ApiErrorResponseWriter.class, ApiExceptionHandler.class})
class StoreControllerSecurityTests {

	private static final UUID TENANT_ID = UUID.randomUUID();

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private StoreUseCase storeUseCase;

	@MockitoBean
	private JwtDecoder storeJwtDecoder;

	@Test
	void unauthenticatedRequestUsesSharedErrorShape() throws Exception {
		mockMvc.perform(get("/api/v1/owner/stores/{storeId}", UUID.randomUUID()))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
				.andExpect(jsonPath("$.details").isArray())
				.andExpect(jsonPath("$.correlationId").isNotEmpty())
				.andExpect(jsonPath("$.timestamp").isNotEmpty());
	}

	@Test
	void rejectsNonOwnerRole() throws Exception {
		mockMvc.perform(get("/api/v1/owner/stores/{storeId}", UUID.randomUUID())
						.with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CASHIER"))))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
	}

	@Test
	void ownerWithoutTenantClaimIsForbidden() throws Exception {
		mockMvc.perform(post("/api/v1/owner/stores")
						.with(jwt().authorities(new SimpleGrantedAuthority("ROLE_OWNER")))
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"commercialName":"Tienda Centro","city":"Quito",
								 "neighborhood":"Centro","openingHours":"09:00-17:00"}
								"""))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
	}

	@Test
	void bodyCannotSelectTenant() throws Exception {
		Store created = Store.create(TENANT_ID, "Tienda Centro", "Quito", "Centro", "09:00-17:00", false);
		when(storeUseCase.create(any(), any(), any(), any(), any(), any(Boolean.class))).thenReturn(created);

		mockMvc.perform(post("/api/v1/owner/stores")
						.with(jwt()
								.jwt(token -> token.claim("tenant_id", TENANT_ID.toString()))
								.authorities(new SimpleGrantedAuthority("ROLE_OWNER")))
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"commercialName":"Tienda Centro","city":"Quito",
								 "neighborhood":"Centro","openingHours":"09:00-17:00",
								 "tenantId":"00000000-0000-0000-0000-000000000001"}
								"""))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.tenantId").value(TENANT_ID.toString()));

		verify(storeUseCase).create(
				TENANT_ID,
				"Tienda Centro",
				"Quito",
				"Centro",
				"09:00-17:00",
				false);
	}
}
