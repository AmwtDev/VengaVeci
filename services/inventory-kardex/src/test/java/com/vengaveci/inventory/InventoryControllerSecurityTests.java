package com.vengaveci.inventory;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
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
import java.util.List;
import java.util.Set;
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

import com.vengaveci.inventory.adapter.in.web.ApiErrorResponseWriter;
import com.vengaveci.inventory.adapter.in.web.ApiExceptionHandler;
import com.vengaveci.inventory.adapter.in.web.CallerTenantResolver;
import com.vengaveci.inventory.adapter.in.web.InventoryAccess;
import com.vengaveci.inventory.adapter.in.web.InventoryController;
import com.vengaveci.inventory.application.exception.IdempotencyKeyReusedException;
import com.vengaveci.inventory.application.usecase.ReceiptResult;
import com.vengaveci.inventory.application.usecase.RecordReceiptUseCase;
import com.vengaveci.inventory.application.usecase.StockQueryUseCase;
import com.vengaveci.inventory.domain.ReceivedLot;
import com.vengaveci.inventory.domain.StockReceipt;

@WebMvcTest(
		value = InventoryController.class,
		properties = {
				"spring.cloud.config.enabled=false",
				"spring.cloud.discovery.enabled=false",
				"eureka.client.enabled=false",
				"spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost/realms/vengaveci",
				"spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost/realms/vengaveci/certs"
		})
@Import({
		InventorySecurityConfiguration.class,
		ApiErrorResponseWriter.class,
		ApiExceptionHandler.class,
		CallerTenantResolver.class,
		InventoryAccess.class
})
class InventoryControllerSecurityTests {

	private static final UUID TENANT_ID = UUID.randomUUID();
	private static final UUID PRODUCT_ID = UUID.randomUUID();
	private static final String RECEIPTS = "/api/v1/inventory/receipts";
	private static final String KARDEX = "/api/v1/inventory/kardex";
	private static final String BALANCES = "/api/v1/inventory/balances";

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private RecordReceiptUseCase recordReceipt;

	@MockitoBean
	private StockQueryUseCase stockQuery;

	@MockitoBean
	private JwtDecoder inventoryJwtDecoder;

	private static RequestPostProcessor staff(String role) {
		return jwt()
				.jwt(token -> token.subject(role.toLowerCase() + "-1").claim("tenant_id", TENANT_ID.toString()))
				.authorities(new SimpleGrantedAuthority("ROLE_" + role));
	}

	private static String receiptBody(String item) {
		return "{\"supplierReference\":\"Factura 1\",\"items\":[" + item + "]}";
	}

	private static String validItem() {
		return "{\"productId\":\"" + PRODUCT_ID + "\",\"quantity\":2.5,\"unitCostCents\":95}";
	}

	private static MockHttpServletRequestBuilder receipt(String body) {
		return post(RECEIPTS).contentType(MediaType.APPLICATION_JSON).content(body);
	}

	@Test
	void unauthenticatedRequestUsesSharedErrorShape() throws Exception {
		mockMvc.perform(get(BALANCES))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
				.andExpect(jsonPath("$.details").isArray())
				.andExpect(jsonPath("$.correlationId").isNotEmpty())
				.andExpect(jsonPath("$.timestamp").isNotEmpty());
	}

	@Test
	void cashierCannotRecordReceiptsOrReadTheKardex() throws Exception {
		mockMvc.perform(receipt(receiptBody(validItem())).with(staff("CASHIER")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
		mockMvc.perform(get(KARDEX).param("productId", PRODUCT_ID.toString()).with(staff("CASHIER")))
				.andExpect(status().isForbidden());
		verifyNoInteractions(recordReceipt, stockQuery);
	}

	@Test
	void cashierReadsTheTenantsBalances() throws Exception {
		when(stockQuery.balances(TENANT_ID, Set.of(PRODUCT_ID))).thenReturn(List.of());
		mockMvc.perform(get(BALANCES).param("productId", PRODUCT_ID.toString()).with(staff("CASHIER")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items").isArray());
		verify(stockQuery).balances(TENANT_ID, Set.of(PRODUCT_ID));
	}

	@Test
	void adminSaasAndCustomerAreDeniedEverywhere() throws Exception {
		for (String role : List.of("ADMIN_SAAS", "CUSTOMER")) {
			mockMvc.perform(get(BALANCES).with(staff(role))).andExpect(status().isForbidden());
			mockMvc.perform(get(KARDEX).param("productId", PRODUCT_ID.toString()).with(staff(role)))
					.andExpect(status().isForbidden());
			mockMvc.perform(receipt(receiptBody(validItem())).with(staff(role))).andExpect(status().isForbidden());
		}
		verifyNoInteractions(recordReceipt, stockQuery);
	}

	@Test
	void ownerWithoutTenantClaimIsForbidden() throws Exception {
		mockMvc.perform(get(BALANCES).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_OWNER"))))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
		verifyNoInteractions(stockQuery);
	}

	@Test
	void bodyCannotSelectTenantAndReplaysAreFlagged() throws Exception {
		UUID receiptId = UUID.randomUUID();
		Instant now = Instant.parse("2026-12-28T15:00:00Z");
		StockReceipt stored = new StockReceipt(receiptId, TENANT_ID, "Factura 1", now, now, List.of(
				new ReceivedLot(UUID.randomUUID(), 1, PRODUCT_ID, new BigDecimal("2.500"), 95, null,
						new BigDecimal("2.500"))));
		when(recordReceipt.record(eq(TENANT_ID), eq("owner-1"), any(), eq("factura-001"), any()))
				.thenReturn(new ReceiptResult(stored, true));

		mockMvc.perform(receipt("{\"tenantId\":\"" + UUID.randomUUID() + "\",\"items\":[" + validItem() + "]}")
						.header("Idempotency-Key", "factura-001")
						.with(staff("OWNER")))
				.andExpect(status().isCreated())
				.andExpect(header().string("Idempotent-Replayed", "true"))
				.andExpect(jsonPath("$.tenantId").value(TENANT_ID.toString()))
				.andExpect(jsonPath("$.items[0].quantity").value(2.5));
	}

	@Test
	void reusedKeyIsAConflict() throws Exception {
		when(recordReceipt.record(any(), any(), any(), any(), any()))
				.thenThrow(new IdempotencyKeyReusedException());
		mockMvc.perform(receipt(receiptBody(validItem())).header("Idempotency-Key", "k1").with(staff("OWNER")))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("IDEMPOTENCY_KEY_REUSED"));
	}

	@Test
	void invalidValuesAreValidationErrorsNamingTheField() throws Exception {
		String product = "\"productId\":\"" + PRODUCT_ID + "\"";
		List<String[]> cases = List.of(
				new String[] {"{\"items\":[]}", "items"},
				new String[] {"{}", "items"},
				new String[] {receiptBody("{" + product + ",\"quantity\":0,\"unitCostCents\":1}"), "items[0].quantity"},
				new String[] {receiptBody("{" + product + ",\"quantity\":1.0001,\"unitCostCents\":1}"),
						"items[0].quantity"},
				new String[] {receiptBody("{" + product + ",\"quantity\":1,\"unitCostCents\":-1}"),
						"items[0].unitCostCents"},
				new String[] {receiptBody("{\"productId\":\"nope\",\"quantity\":1,\"unitCostCents\":1}"),
						"items[0].productId"});
		for (String[] testCase : cases) {
			mockMvc.perform(receipt(testCase[0]).with(staff("OWNER")))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
					.andExpect(jsonPath("$.details[0]").value(testCase[1]));
		}
		mockMvc.perform(receipt(receiptBody(validItem())).header("Idempotency-Key", "has spaces")
						.with(staff("OWNER")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("Idempotency-Key"));
		mockMvc.perform(get(KARDEX).with(staff("OWNER")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("productId"));
		mockMvc.perform(get(KARDEX).param("productId", PRODUCT_ID.toString()).param("limit", "201")
						.with(staff("OWNER")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("limit"));
		mockMvc.perform(get(KARDEX).param("productId", PRODUCT_ID.toString()).param("cursor", "0")
						.with(staff("OWNER")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("cursor"));
		verifyNoInteractions(recordReceipt);
		verify(stockQuery, org.mockito.Mockito.never()).kardex(any(), any(), any(), anyInt());
	}
}
