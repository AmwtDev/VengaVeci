package com.vengaveci.waste;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.vengaveci.waste.adapter.in.web.ApiErrorResponseWriter;
import com.vengaveci.waste.adapter.in.web.ApiExceptionHandler;
import com.vengaveci.waste.adapter.in.web.CallerTenantResolver;
import com.vengaveci.waste.adapter.in.web.EvidenceController;
import com.vengaveci.waste.adapter.in.web.ExpenseController;
import com.vengaveci.waste.adapter.in.web.WasteAccess;
import com.vengaveci.waste.adapter.in.web.WasteController;
import com.vengaveci.waste.application.exception.ExpenseNotFoundException;
import com.vengaveci.waste.application.exception.IdempotencyKeyReusedException;
import com.vengaveci.waste.application.exception.EvidenceRejectedException;
import com.vengaveci.waste.application.usecase.EvidenceUseCase;
import com.vengaveci.waste.application.usecase.ExpenseUseCase;
import com.vengaveci.waste.application.usecase.Recorded;
import com.vengaveci.waste.application.usecase.WasteUseCase;
import com.vengaveci.waste.domain.Page;
import com.vengaveci.waste.domain.WasteItem;
import com.vengaveci.waste.domain.WasteReason;
import com.vengaveci.waste.domain.WasteRecord;

@WebMvcTest(
		value = {ExpenseController.class, WasteController.class, EvidenceController.class},
		properties = {
				"spring.cloud.config.enabled=false",
				"spring.cloud.discovery.enabled=false",
				"eureka.client.enabled=false",
				"spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost/realms/vengaveci",
				"spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost/realms/vengaveci/certs"
		})
@Import({
		WasteSecurityConfiguration.class,
		ApiErrorResponseWriter.class,
		ApiExceptionHandler.class,
		CallerTenantResolver.class,
		WasteAccess.class
})
class WasteControllerSecurityTests {

	private static final UUID TENANT_ID = UUID.randomUUID();
	private static final UUID PRODUCT_ID = UUID.randomUUID();
	private static final String EXPENSES = "/api/v1/expenses";
	private static final String WASTE = "/api/v1/waste";
	private static final String EXPENSE_BODY =
			"{\"category\":\"UTILITIES\",\"amountCents\":4250,\"expenseDate\":\"2026-12-28\"}";

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private ExpenseUseCase expenses;

	@MockitoBean
	private WasteUseCase waste;

	@MockitoBean
	private EvidenceUseCase evidence;

	@MockitoBean
	private JwtDecoder wasteJwtDecoder;

	private static RequestPostProcessor staff(String role) {
		return jwt()
				.jwt(token -> token.subject(role.toLowerCase() + "-1").claim("tenant_id", TENANT_ID.toString()))
				.authorities(new SimpleGrantedAuthority("ROLE_" + role));
	}

	private static String wasteBody(String item) {
		return "{\"note\":\"Nevera\",\"items\":[" + item + "]}";
	}

	private static String validItem() {
		return "{\"productId\":\"" + PRODUCT_ID + "\",\"quantity\":2.5,\"reason\":\"EXPIRED\"}";
	}

	private static MockHttpServletRequestBuilder postJson(String path, String body) {
		return post(path).contentType(MediaType.APPLICATION_JSON).content(body);
	}

	@Test
	void unauthenticatedRequestUsesSharedErrorShape() throws Exception {
		mockMvc.perform(get(WASTE))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
				.andExpect(jsonPath("$.details").isArray())
				.andExpect(jsonPath("$.correlationId").isNotEmpty())
				.andExpect(jsonPath("$.timestamp").isNotEmpty());
	}

	@Test
	void cashierRecordsWasteButNeverSeesExpenses() throws Exception {
		mockMvc.perform(postJson(EXPENSES, EXPENSE_BODY).with(staff("CASHIER")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
		mockMvc.perform(get(EXPENSES).with(staff("CASHIER"))).andExpect(status().isForbidden());
		mockMvc.perform(get(EXPENSES + "/" + UUID.randomUUID()).with(staff("CASHIER")))
				.andExpect(status().isForbidden());
		verifyNoInteractions(expenses);

		when(waste.record(eq(TENANT_ID), eq("cashier-1"), any(), eq(null), any()))
				.thenReturn(new Recorded<>(stored(), false));
		mockMvc.perform(postJson(WASTE, wasteBody(validItem())).with(staff("CASHIER")))
				.andExpect(status().isCreated())
				.andExpect(header().string("Idempotent-Replayed", "false"))
				.andExpect(jsonPath("$.tenantId").value(TENANT_ID.toString()))
				.andExpect(jsonPath("$.items[0].reason").value("EXPIRED"));
	}

	@Test
	void adminSaasAndCustomerAreDeniedEverywhere() throws Exception {
		for (String role : List.of("ADMIN_SAAS", "CUSTOMER")) {
			mockMvc.perform(get(WASTE).with(staff(role))).andExpect(status().isForbidden());
			mockMvc.perform(postJson(WASTE, wasteBody(validItem())).with(staff(role)))
					.andExpect(status().isForbidden());
			mockMvc.perform(get(EXPENSES).with(staff(role))).andExpect(status().isForbidden());
			mockMvc.perform(postJson(EXPENSES, EXPENSE_BODY).with(staff(role))).andExpect(status().isForbidden());
		}
		verifyNoInteractions(expenses, waste);
	}

	@Test
	void ownerWithoutTenantClaimIsForbidden() throws Exception {
		mockMvc.perform(get(EXPENSES).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_OWNER"))))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
		verifyNoInteractions(expenses);
	}

	@Test
	void ownerListsExpensesWithTheirTotal() throws Exception {
		when(expenses.list(eq(TENANT_ID), any(), eq(null), eq(50)))
				.thenReturn(new ExpenseUseCase.Listing(new Page<>(List.of(), null), 34250));
		mockMvc.perform(get(EXPENSES).param("from", "2026-12-01").param("to", "2026-12-31").with(staff("OWNER")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalCents").value(34250))
				.andExpect(jsonPath("$.items").isArray());
		verify(expenses).list(eq(TENANT_ID), eq(new com.vengaveci.waste.application.port.out.ExpenseRepository.Filter(
				LocalDate.parse("2026-12-01"), LocalDate.parse("2026-12-31"), null)), eq(null), eq(50));
	}

	@Test
	void missingRecordsAreNotFoundAndReusedKeysConflict() throws Exception {
		when(expenses.get(any(), any())).thenThrow(new ExpenseNotFoundException());
		mockMvc.perform(get(EXPENSES + "/" + UUID.randomUUID()).with(staff("OWNER")))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("EXPENSE_NOT_FOUND"));
		when(waste.record(any(), any(), any(), any(), any())).thenThrow(new IdempotencyKeyReusedException());
		mockMvc.perform(postJson(WASTE, wasteBody(validItem())).header("Idempotency-Key", "k1").with(staff("OWNER")))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
	}

	@Test
	void invalidValuesAreValidationErrorsNamingTheField() throws Exception {
		String product = "\"productId\":\"" + PRODUCT_ID + "\"";
		List<String[]> wasteCases = List.of(
				new String[] {"{\"items\":[]}", "items"},
				new String[] {"{}", "items"},
				new String[] {wasteBody("{" + product + ",\"quantity\":0,\"reason\":\"EXPIRED\"}"),
						"items[0].quantity"},
				new String[] {wasteBody("{" + product + ",\"quantity\":1.0001,\"reason\":\"EXPIRED\"}"),
						"items[0].quantity"},
				new String[] {wasteBody("{" + product + ",\"quantity\":1}"), "items[0].reason"},
				new String[] {wasteBody("{\"productId\":\"nope\",\"quantity\":1,\"reason\":\"EXPIRED\"}"),
						"items[0].productId"});
		for (String[] testCase : wasteCases) {
			mockMvc.perform(postJson(WASTE, testCase[0]).with(staff("OWNER")))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
					.andExpect(jsonPath("$.details[0]").value(testCase[1]));
		}
		List<String[]> expenseCases = List.of(
				new String[] {"{\"category\":\"RENT\",\"amountCents\":0,\"expenseDate\":\"2026-12-28\"}",
						"amountCents"},
				new String[] {"{\"category\":\"RENT\",\"amountCents\":10}", "expenseDate"},
				new String[] {"{\"category\":\"RENT\",\"amountCents\":10,\"expenseDate\":\"2026-12-28\","
						+ "\"storeId\":\"x\"}", "storeId"});
		for (String[] testCase : expenseCases) {
			mockMvc.perform(postJson(EXPENSES, testCase[0]).with(staff("OWNER")))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.details[0]").value(testCase[1]));
		}
		mockMvc.perform(get(EXPENSES).param("category", "FOOD").with(staff("OWNER")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("category"));
		mockMvc.perform(get(WASTE).param("from", "28-12-2026").with(staff("OWNER")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("from"));
		mockMvc.perform(get(WASTE).param("limit", "201").with(staff("OWNER")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("limit"));
		mockMvc.perform(get(WASTE + "/not-a-uuid").with(staff("OWNER")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("wasteId"));
		verifyNoInteractions(expenses, waste);
	}

	@Test
	void evidenceRoutesFollowTheWasteRolesAndValidateTheirInput() throws Exception {
		String path = WASTE + "/" + UUID.randomUUID() + "/evidence";
		String body = "{\"contentType\":\"image/jpeg\",\"sizeBytes\":2048}";
		for (String role : List.of("ADMIN_SAAS", "CUSTOMER")) {
			mockMvc.perform(postJson(path, body).with(staff(role))).andExpect(status().isForbidden());
			mockMvc.perform(get(path).with(staff(role))).andExpect(status().isForbidden());
		}
		mockMvc.perform(postJson(path, "{\"contentType\":\"image/jpeg\",\"sizeBytes\":0}").with(staff("CASHIER")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("sizeBytes"));
		mockMvc.perform(postJson(WASTE + "/nope/evidence", body).with(staff("CASHIER")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("wasteId"));
		verifyNoInteractions(evidence);

		when(evidence.confirm(any(), any(), any())).thenThrow(new EvidenceRejectedException());
		mockMvc.perform(post(path + "/" + UUID.randomUUID() + "/confirmation").with(staff("CASHIER")))
				.andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.code").value("EVIDENCE_REJECTED"));
	}

	private static WasteRecord stored() {
		Instant now = Instant.parse("2026-12-28T20:00:00Z");
		return new WasteRecord(UUID.randomUUID(), TENANT_ID, null, now, "Nevera", "cashier-1", now,
				List.of(new WasteItem(1, PRODUCT_ID, new BigDecimal("2.5"), WasteReason.EXPIRED)));
	}
}
