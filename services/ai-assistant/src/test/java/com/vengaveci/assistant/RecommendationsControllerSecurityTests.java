package com.vengaveci.assistant;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.vengaveci.assistant.adapter.in.web.ApiErrorResponseWriter;
import com.vengaveci.assistant.adapter.in.web.ApiExceptionHandler;
import com.vengaveci.assistant.adapter.in.web.CallerTenantResolver;
import com.vengaveci.assistant.application.exception.RecommendationNotFoundException;
import com.vengaveci.assistant.application.exception.RecommendationNotPendingException;
import com.vengaveci.assistant.application.usecase.RecommendationQueryUseCase;
import com.vengaveci.assistant.domain.Page;
import com.vengaveci.assistant.domain.Proposal;
import com.vengaveci.assistant.domain.Recommendation;
import com.vengaveci.assistant.domain.RecommendationStatus;

@WebMvcTest(
		properties = {
				"spring.cloud.config.enabled=false",
				"spring.cloud.discovery.enabled=false",
				"eureka.client.enabled=false",
				"spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost/realms/vengaveci",
				"spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost/realms/vengaveci/certs"
		})
@Import({
		AssistantSecurityConfiguration.class,
		ApiErrorResponseWriter.class,
		ApiExceptionHandler.class,
		CallerTenantResolver.class
})
class RecommendationsControllerSecurityTests {

	private static final UUID TENANT_ID = UUID.randomUUID();
	private static final UUID OTHER_TENANT = UUID.randomUUID();
	private static final Instant NOW = Instant.parse("2026-12-29T17:00:00Z");

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private RecommendationQueryUseCase recommendations;

	@MockitoBean
	private JwtDecoder assistantJwtDecoder;

	private static RequestPostProcessor caller(String role, Object tenant) {
		return jwt()
				.jwt(token -> {
					token.subject(role.toLowerCase() + "-1");
					if (tenant != null) {
						token.claim("tenant_id", tenant.toString());
					}
				})
				.authorities(new SimpleGrantedAuthority("ROLE_" + role));
	}

	private static Recommendation recommendation(Instant validUntil) {
		Proposal proposal = new Proposal("Canasta de rescate",
				List.of(new Proposal.Item(Fixtures.PRODUCT, new BigDecimal("4.000"))), 550, 24, "Retira hoy.",
				"Vence pronto.", new BigDecimal("0.60"));
		return new Recommendation(UUID.randomUUID(), TENANT_ID, UUID.randomUUID(), Fixtures.LOT, Fixtures.PRODUCT,
				RecommendationStatus.PENDING_REVIEW, Recommendation.Source.RULES, proposal, 500, 550, "rules", "1",
				"rescue-basket.v1", "a".repeat(64), null, List.of(), NOW.minusSeconds(60), validUntil, null, null,
				null, null, NOW);
	}

	@Test
	void anOwnerListsTheTokensTenantAndPastValidityReadsAsExpired() throws Exception {
		when(recommendations.now()).thenReturn(NOW);
		when(recommendations.list(TENANT_ID, null, null, 20))
				.thenReturn(new Page<>(List.of(recommendation(NOW.minusSeconds(1))), "1767027600000_" + UUID.randomUUID()));

		mockMvc.perform(get("/api/v1/recommendations?tenantId=" + OTHER_TENANT).with(caller("OWNER", TENANT_ID)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].status").value("EXPIRED"))
				.andExpect(jsonPath("$.items[0].items[0].quantity").value("4.000"))
				.andExpect(jsonPath("$.items[0].minimumPriceCents").value(550))
				.andExpect(jsonPath("$.items[0].tenantId").doesNotExist())
				.andExpect(jsonPath("$.items[0].decidedBy").doesNotExist())
				.andExpect(jsonPath("$.nextCursor").exists());
		verify(recommendations).list(TENANT_ID, null, null, 20);
	}

	@Test
	void onlyOwnersWithAValidTenantGetIn() throws Exception {
		mockMvc.perform(get("/api/v1/recommendations"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
		UUID id = UUID.randomUUID();
		for (String role : List.of("CASHIER", "CUSTOMER", "ADMIN_SAAS")) {
			mockMvc.perform(get("/api/v1/recommendations").with(caller(role, TENANT_ID)))
					.andExpect(status().isForbidden());
			mockMvc.perform(get("/api/v1/recommendations/" + id).with(caller(role, TENANT_ID)))
					.andExpect(status().isForbidden());
			mockMvc.perform(post("/api/v1/recommendations/" + id + "/dismissal").with(caller(role, TENANT_ID)))
					.andExpect(status().isForbidden());
		}
		mockMvc.perform(get("/api/v1/recommendations").with(caller("OWNER", null)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
		verifyNoInteractions(recommendations);
	}

	@Test
	void badQueriesNameTheField() throws Exception {
		for (String[] testCase : new String[][] {
				{"?status=open", "status"},
				{"?cursor=0", "cursor"},
				{"?limit=101", "limit"},
				{"/not-a-uuid", "recommendationId"}}) {
			mockMvc.perform(get("/api/v1/recommendations" + testCase[0]).with(caller("OWNER", TENANT_ID)))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
					.andExpect(jsonPath("$.details[0]").value(testCase[1]));
		}
		verifyNoInteractions(recommendations);
	}

	@Test
	void missingAndDecidedRecommendationsAnswer404And409() throws Exception {
		UUID missing = UUID.randomUUID();
		UUID decided = UUID.randomUUID();
		when(recommendations.get(TENANT_ID, missing)).thenThrow(new RecommendationNotFoundException());
		when(recommendations.dismiss(TENANT_ID, decided, "owner-1")).thenThrow(new RecommendationNotPendingException());

		mockMvc.perform(get("/api/v1/recommendations/" + missing).with(caller("OWNER", TENANT_ID)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		mockMvc.perform(post("/api/v1/recommendations/" + decided + "/dismissal").with(caller("OWNER", TENANT_ID)))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("RECOMMENDATION_NOT_PENDING"));
	}
}
