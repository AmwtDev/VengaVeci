package com.vengaveci.promotions;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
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
import java.time.LocalDate;
import java.util.List;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.vengaveci.promotions.adapter.in.web.ApiErrorResponseWriter;
import com.vengaveci.promotions.adapter.in.web.ApiExceptionHandler;
import com.vengaveci.promotions.adapter.in.web.CallerTenantResolver;
import com.vengaveci.promotions.adapter.in.web.PromotionsAccess;
import com.vengaveci.promotions.adapter.in.web.PromotionsController;
import com.vengaveci.promotions.application.exception.ConcurrentChangeException;
import com.vengaveci.promotions.application.exception.PromotionNotFoundException;
import com.vengaveci.promotions.application.usecase.PromotionDecisionUseCase;
import com.vengaveci.promotions.application.usecase.PromotionQueryUseCase;
import com.vengaveci.promotions.domain.Promotion;
import com.vengaveci.promotions.domain.PromotionRuleException;
import com.vengaveci.promotions.domain.PromotionRuleException.Reason;
import com.vengaveci.promotions.domain.PromotionStatus;
import com.vengaveci.promotions.domain.RescuePricing;

@WebMvcTest(
		value = PromotionsController.class,
		properties = {
				"spring.cloud.config.enabled=false",
				"spring.cloud.discovery.enabled=false",
				"eureka.client.enabled=false",
				"spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost/realms/vengaveci",
				"spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost/realms/vengaveci/certs"
		})
@Import({
		PromotionsSecurityConfiguration.class,
		ApiErrorResponseWriter.class,
		ApiExceptionHandler.class,
		CallerTenantResolver.class,
		PromotionsAccess.class
})
class PromotionsControllerSecurityTests {

	private static final UUID TENANT_ID = UUID.randomUUID();
	private static final UUID OTHER_TENANT = UUID.randomUUID();
	private static final UUID PROMOTION_ID = UUID.randomUUID();
	private static final UUID STORE_ID = UUID.randomUUID();
	private static final Instant NOW = Instant.parse("2026-12-29T15:00:00Z");
	private static final String PROMOTIONS = "/api/v1/promotions";

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private PromotionQueryUseCase query;

	@MockitoBean
	private PromotionDecisionUseCase decisions;

	@MockitoBean
	private JwtDecoder promotionsJwtDecoder;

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

	private static Promotion promotion() {
		return Promotion.propose(PROMOTION_ID, TENANT_ID, UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
				LocalDate.parse("2026-12-30"), new BigDecimal("4.000"), 100,
				new RescuePricing(new BigDecimal("0.10")).price(new BigDecimal("4.000"), 100), NOW,
				Instant.parse("2026-12-31T05:00:00Z"));
	}

	private void approvalFails(Exception failure) throws Exception {
		when(decisions.approve(eq(TENANT_ID), eq(PROMOTION_ID), any(), eq("owner-1"), any())).thenThrow(failure);
	}

	@Test
	void unauthenticatedRequestUsesTheSharedErrorShape() throws Exception {
		mockMvc.perform(get(PROMOTIONS))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
				.andExpect(jsonPath("$.details").isArray())
				.andExpect(jsonPath("$.correlationId").isNotEmpty());
	}

	@Test
	void cashierCustomerAndAdminSaasAreForbiddenAndNothingRuns() throws Exception {
		for (String role : List.of("CASHIER", "CUSTOMER", "ADMIN_SAAS")) {
			mockMvc.perform(get(PROMOTIONS).with(caller(role, TENANT_ID)))
					.andExpect(status().isForbidden())
					.andExpect(jsonPath("$.code").value("FORBIDDEN"));
			mockMvc.perform(post(PROMOTIONS + "/" + PROMOTION_ID + "/publication").with(caller(role, TENANT_ID)))
					.andExpect(status().isForbidden());
		}
		verifyNoInteractions(query, decisions);
	}

	@Test
	void anOwnerWithoutATenantClaimIsForbidden() throws Exception {
		mockMvc.perform(get(PROMOTIONS).with(caller("OWNER", null))).andExpect(status().isForbidden());
		verifyNoInteractions(query);
	}

	@Test
	void theTenantComesFromTheTokenEvenWhenTheRequestNamesAnother() throws Exception {
		when(query.now()).thenReturn(NOW);
		when(query.list(TENANT_ID, PromotionStatus.PROPOSED)).thenReturn(List.of(promotion()));
		mockMvc.perform(get(PROMOTIONS + "?status=PROPOSED&tenantId=" + OTHER_TENANT).with(caller("OWNER", TENANT_ID)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].promotionId").value(PROMOTION_ID.toString()))
				.andExpect(jsonPath("$.items[0].tenantId").value(TENANT_ID.toString()))
				.andExpect(jsonPath("$.items[0].status").value("PROPOSED"))
				.andExpect(jsonPath("$.items[0].minimumPriceCents").value(440))
				.andExpect(jsonPath("$.items[0].suggestedPriceCents").value(440));

		when(decisions.approve(eq(TENANT_ID), eq(PROMOTION_ID), any(), eq("owner-1"), any()))
				.thenReturn(promotion().approve(STORE_ID, null, null, null, "owner-1", NOW));
		mockMvc.perform(post(PROMOTIONS + "/" + PROMOTION_ID + "/approval").with(caller("OWNER", TENANT_ID))
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"storeId\":\"" + STORE_ID + "\",\"tenantId\":\"" + OTHER_TENANT + "\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("APPROVED"))
				.andExpect(jsonPath("$.priceCents").value(440));
		verify(decisions).approve(eq(TENANT_ID), eq(PROMOTION_ID),
				eq(new PromotionDecisionUseCase.Approval(STORE_ID, null, null, null)), eq("owner-1"), any());
	}

	@Test
	void invalidInputIsAValidationError() throws Exception {
		mockMvc.perform(get(PROMOTIONS + "?status=MAYBE").with(caller("OWNER", TENANT_ID)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("status"));
		mockMvc.perform(get(PROMOTIONS + "/not-a-uuid").with(caller("OWNER", TENANT_ID)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("promotionId"));
		mockMvc.perform(post(PROMOTIONS + "/" + PROMOTION_ID + "/approval").with(caller("OWNER", TENANT_ID))
						.contentType(MediaType.APPLICATION_JSON).content("{\"priceCents\":0}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
				.andExpect(jsonPath("$.details[0]").value("priceCents"))
				.andExpect(jsonPath("$.details[1]").value("storeId"));
		mockMvc.perform(post(PROMOTIONS + "/" + PROMOTION_ID + "/rejection").with(caller("OWNER", TENANT_ID))
						.contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"  \"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("reason"));
		verifyNoInteractions(decisions);
	}

	@Test
	void ruleViolationsMapToTheirErrorCodes() throws Exception {
		String body = "{\"storeId\":\"" + STORE_ID + "\",\"priceCents\":100}";
		Object[][] cases = {
				{new PromotionRuleException(Reason.BELOW_MINIMUM_PRICE, "x"), 422, "BELOW_MINIMUM_PRICE"},
				{new PromotionRuleException(Reason.INVALID_STATE, "x"), 409, "INVALID_PROMOTION_STATE"},
				{new PromotionRuleException(Reason.EXPIRED, "x"), 409, "PROMOTION_EXPIRED"},
				{new ConcurrentChangeException(), 409, "CONCURRENT_UPDATE"},
				{new PromotionNotFoundException(), 404, "NOT_FOUND"}};
		for (Object[] testCase : cases) {
			approvalFails((Exception) testCase[0]);
			mockMvc.perform(post(PROMOTIONS + "/" + PROMOTION_ID + "/approval").with(caller("OWNER", TENANT_ID))
							.contentType(MediaType.APPLICATION_JSON).content(body))
					.andExpect(status().is((int) testCase[1]))
					.andExpect(jsonPath("$.code").value((String) testCase[2]));
		}
	}
}
