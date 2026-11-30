package com.vengaveci.stores;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;

import com.vengaveci.stores.adapter.in.web.StoreController;
import com.vengaveci.stores.adapter.in.web.StoreExceptionHandler;
import com.vengaveci.stores.application.exception.StoreNotFoundException;
import com.vengaveci.stores.application.usecase.ActivateStoreUseCase;
import com.vengaveci.stores.application.usecase.CreateStoreUseCase;
import com.vengaveci.stores.application.usecase.GetStoreUseCase;
import com.vengaveci.stores.application.usecase.UpdateStoreUseCase;
import com.vengaveci.stores.domain.Store;

@WebMvcTest(StoreController.class)
@Import({StoreSecurityConfiguration.class, StoreExceptionHandler.class, TenantClaimAuthorization.class})
class StoreControllerSecurityTests {

	private static final UUID STORE_ID = UUID.randomUUID();

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private CreateStoreUseCase createStore;

	@MockitoBean
	private GetStoreUseCase getStore;

	@MockitoBean
	private UpdateStoreUseCase updateStore;

	@MockitoBean
	private ActivateStoreUseCase activateStore;

	@MockitoBean
	private JwtDecoder storeJwtDecoder;

	@BeforeEach
	void setUp() {
		when(getStore.execute(STORE_ID, "tenant-1")).thenReturn(
				Store.create("owner-1", "tenant-1", "Veci Market", "Bogotá", "Chapinero", List.of(), true));
		when(updateStore.execute(
				STORE_ID,
				"tenant-1",
				"Veci Market",
				"Bogotá",
				"Chapinero",
				List.of(),
				true))
				.thenReturn(Store.create(
						"owner-1", "tenant-1", "Veci Market", "Bogotá", "Chapinero", List.of(), true));
	}

	@Test
	void requiresAuthentication() throws Exception {
		mockMvc.perform(get("/api/v1/stores/{storeId}", STORE_ID))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void rejectsRequestsWithoutTenantClaim() throws Exception {
		mockMvc.perform(get("/api/v1/stores/{storeId}", STORE_ID)
						.with(jwt()
								.jwt(token -> token.subject("owner-1"))
								.authorities(new SimpleGrantedAuthority("ROLE_OWNER"))))
				.andExpect(status().isForbidden());
	}

	@Test
	void requiresOwnerRole() throws Exception {
		mockMvc.perform(get("/api/v1/stores/{storeId}", STORE_ID)
						.with(jwt()
								.jwt(token -> token.subject("owner-1").claim("tenant_id", "tenant-1"))
								.authorities(new SimpleGrantedAuthority("ROLE_ADMIN_SAAS"))))
				.andExpect(status().isForbidden());
	}

	@Test
	void readsOnlyWithinAuthenticatedTenantRatherThanSubject() throws Exception {
		mockMvc.perform(get("/api/v1/stores/{storeId}", STORE_ID)
						.with(jwt()
								.jwt(token -> token.subject("different-sub").claim("tenant_id", "tenant-1"))
								.authorities(new SimpleGrantedAuthority("ROLE_OWNER"))))
				.andExpect(status().isOk());

		verify(getStore).execute(STORE_ID, "tenant-1");
	}

	@Test
	void hidesStoreFromDifferentTenantAndDoesNotRevealExistence() throws Exception {
		when(getStore.execute(STORE_ID, "tenant-2")).thenThrow(new StoreNotFoundException());

		var result = mockMvc.perform(get("/api/v1/stores/{storeId}", STORE_ID)
						.with(jwt()
								.jwt(token -> token.subject("owner-2").claim("tenant_id", "tenant-2"))
								.authorities(new SimpleGrantedAuthority("ROLE_OWNER"))))
				.andExpect(status().isNotFound())
				.andReturn();

		org.assertj.core.api.Assertions.assertThat(result.getResponse().getContentAsString())
				.doesNotContain("tenant-1", "owner-1", STORE_ID.toString());
		verify(getStore).execute(STORE_ID, "tenant-2");
	}

	@Test
	void hidesStoreFromDifferentTenantDuringUpdate() throws Exception {
		when(updateStore.execute(
				STORE_ID,
				"tenant-2",
				"Veci Market",
				"Bogotá",
				"Chapinero",
				List.of(),
				true))
				.thenThrow(new StoreNotFoundException());

		var result = mockMvc.perform(put("/api/v1/stores/{storeId}", STORE_ID)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "commercialName": "Veci Market",
								  "city": "Bogotá",
								  "neighborhood": "Chapinero",
								  "openingHours": [],
								  "pickupEnabled": true
								}
								""")
						.with(jwt()
								.jwt(token -> token.subject("owner-2").claim("tenant_id", "tenant-2"))
								.authorities(new SimpleGrantedAuthority("ROLE_OWNER"))))
				.andExpect(status().isNotFound())
				.andReturn();

		org.assertj.core.api.Assertions.assertThat(result.getResponse().getContentAsString())
				.doesNotContain("tenant-1", "owner-1", STORE_ID.toString());
		verify(updateStore).execute(
				STORE_ID,
				"tenant-2",
				"Veci Market",
				"Bogotá",
				"Chapinero",
				List.of(),
				true);
	}

	@Test
	void scopesUpdatesByTenantClaimAndRetainsSubjectOnlyForCreationAudit() throws Exception {
		mockMvc.perform(put("/api/v1/stores/{storeId}", STORE_ID)
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "commercialName": "Veci Market",
								  "city": "Bogotá",
								  "neighborhood": "Chapinero",
								  "openingHours": [],
								  "pickupEnabled": true
								}
								""")
						.with(jwt()
								.jwt(token -> token.subject("owner-1").claim("tenant_id", "tenant-1"))
								.authorities(new SimpleGrantedAuthority("ROLE_OWNER"))))
				.andExpect(status().isOk());

		verify(updateStore).execute(
				STORE_ID,
				"tenant-1",
				"Veci Market",
				"Bogotá",
				"Chapinero",
				List.of(),
				true);
	}

	@Test
	void createsStoreUsingSubjectForAuditAndTenantClaimForScope() throws Exception {
		when(createStore.execute(
				"owner-1",
				"tenant-1",
				"Veci Market",
				"Bogotá",
				"Chapinero",
				List.of(),
				true))
				.thenReturn(Store.create(
						"owner-1", "tenant-1", "Veci Market", "Bogotá", "Chapinero", List.of(), true));

		mockMvc.perform(post("/api/v1/stores")
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{
								  "commercialName": "Veci Market",
								  "city": "Bogotá",
								  "neighborhood": "Chapinero",
								  "openingHours": [],
								  "pickupEnabled": true
								}
								""")
						.with(jwt()
								.jwt(token -> token.subject("owner-1").claim("tenant_id", "tenant-1"))
								.authorities(new SimpleGrantedAuthority("ROLE_OWNER"))))
				.andExpect(status().isCreated());

		verify(createStore).execute(
				"owner-1",
				"tenant-1",
				"Veci Market",
				"Bogotá",
				"Chapinero",
				List.of(),
				true);
	}
}
