package com.vengaveci.sales;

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

import com.vengaveci.sales.adapter.in.web.ApiErrorResponseWriter;
import com.vengaveci.sales.adapter.in.web.ApiExceptionHandler;
import com.vengaveci.sales.adapter.in.web.CallerTenantResolver;
import com.vengaveci.sales.adapter.in.web.SalesAccess;
import com.vengaveci.sales.adapter.in.web.SalesController;
import com.vengaveci.sales.application.exception.CatalogUnavailableException;
import com.vengaveci.sales.application.exception.PriceMismatchException;
import com.vengaveci.sales.application.exception.ProductNotForSaleException;
import com.vengaveci.sales.application.exception.SaleNotFoundException;
import com.vengaveci.sales.application.port.out.StockAvailability;
import com.vengaveci.sales.application.usecase.RecordSaleUseCase;
import com.vengaveci.sales.application.usecase.SaleQueryUseCase;
import com.vengaveci.sales.application.usecase.SaleResult;
import com.vengaveci.sales.domain.PaymentMethod;
import com.vengaveci.sales.domain.Sale;
import com.vengaveci.sales.domain.SaleLine;
import com.vengaveci.sales.domain.SaleStatus;

@WebMvcTest(
		value = SalesController.class,
		properties = {
				"spring.cloud.config.enabled=false",
				"spring.cloud.discovery.enabled=false",
				"eureka.client.enabled=false",
				"spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost/realms/vengaveci",
				"spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost/realms/vengaveci/certs"
		})
@Import({
		SalesSecurityConfiguration.class,
		ApiErrorResponseWriter.class,
		ApiExceptionHandler.class,
		CallerTenantResolver.class,
		SalesAccess.class
})
class SalesControllerSecurityTests {

	private static final UUID TENANT_ID = UUID.randomUUID();
	private static final UUID PRODUCT_ID = UUID.randomUUID();
	private static final String SALES = "/api/v1/sales";

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private RecordSaleUseCase recordSale;

	@MockitoBean
	private SaleQueryUseCase saleQuery;

	@MockitoBean
	private JwtDecoder salesJwtDecoder;

	@MockitoBean
	private StockAvailability stockAvailability;

	private static RequestPostProcessor staff(String role) {
		return jwt()
				.jwt(token -> token.subject(role.toLowerCase() + "-1").claim("tenant_id", TENANT_ID.toString()))
				.authorities(new SimpleGrantedAuthority("ROLE_" + role));
	}

	private static String item(String productId, String quantity, String price) {
		return "{\"productId\":\"" + productId + "\",\"quantity\":" + quantity + ",\"clientUnitPriceCents\":" + price + "}";
	}

	private static String body(String items) {
		return "{\"paymentMethod\":\"CASH\",\"items\":[" + items + "]}";
	}

	private static MockHttpServletRequestBuilder recordSale(String body, String key) {
		MockHttpServletRequestBuilder request = post(SALES).contentType(MediaType.APPLICATION_JSON).content(body);
		return key == null ? request : request.header("Idempotency-Key", key);
	}

	private static Sale stored() {
		Instant now = Instant.parse("2026-12-28T15:00:00Z");
		return new Sale(UUID.randomUUID(), TENANT_ID, null, SaleStatus.RECORDED, PaymentMethod.CASH,
				List.of(SaleLine.priced(PRODUCT_ID, "Arroz", new BigDecimal("2"), 125)), 250, "cashier-1", "c1", null,
				now);
	}

	@Test
	void unauthenticatedRequestUsesSharedErrorShape() throws Exception {
		mockMvc.perform(get(SALES))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
				.andExpect(jsonPath("$.details").isArray())
				.andExpect(jsonPath("$.correlationId").isNotEmpty());
	}

	@Test
	void cashierRecordsASaleAndTheBodyCannotSelectTheTenant() throws Exception {
		when(recordSale.record(eq(TENANT_ID), eq("cashier-1"), any(), any(), eq("pos-1:0001"), any()))
				.thenReturn(new SaleResult(stored(), false));
		mockMvc.perform(recordSale("{\"tenantId\":\"" + UUID.randomUUID() + "\",\"paymentMethod\":\"CASH\",\"items\":["
						+ item(PRODUCT_ID.toString(), "2", "125") + "]}", "pos-1:0001").with(staff("CASHIER")))
				.andExpect(status().isCreated())
				.andExpect(header().string("Idempotent-Replayed", "false"))
				.andExpect(jsonPath("$.tenantId").value(TENANT_ID.toString()))
				.andExpect(jsonPath("$.totalCents").value(250))
				.andExpect(jsonPath("$.items[0].productName").value("Arroz"));
	}

	@Test
	void adminSaasAndCustomerAreDeniedEverywhere() throws Exception {
		for (String role : List.of("ADMIN_SAAS", "CUSTOMER")) {
			mockMvc.perform(get(SALES).with(staff(role))).andExpect(status().isForbidden());
			mockMvc.perform(get(SALES + "/" + UUID.randomUUID()).with(staff(role))).andExpect(status().isForbidden());
			mockMvc.perform(recordSale(body(item(PRODUCT_ID.toString(), "1", "1")), "k").with(staff(role)))
					.andExpect(status().isForbidden())
					.andExpect(jsonPath("$.code").value("FORBIDDEN"));
		}
		verifyNoInteractions(recordSale, saleQuery);
	}

	@Test
	void staffWithoutTenantClaimIsForbidden() throws Exception {
		mockMvc.perform(get(SALES).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_OWNER"))))
				.andExpect(status().isForbidden());
		verifyNoInteractions(saleQuery);
	}

	@Test
	void aMissingOrMalformedIdempotencyKeyIsAValidationError() throws Exception {
		for (String key : new String[] {null, "has spaces", "x".repeat(101)}) {
			mockMvc.perform(recordSale(body(item(PRODUCT_ID.toString(), "1", "125")), key).with(staff("CASHIER")))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
					.andExpect(jsonPath("$.details[0]").value("Idempotency-Key"));
		}
		verifyNoInteractions(recordSale);
	}

	@Test
	void invalidValuesAreValidationErrorsNamingTheField() throws Exception {
		String product = PRODUCT_ID.toString();
		List<String[]> cases = List.of(
				new String[] {"{\"paymentMethod\":\"CASH\",\"items\":[]}", "items"},
				new String[] {"{\"items\":[" + item(product, "1", "1") + "]}", "paymentMethod"},
				new String[] {body(item(product, "0", "1")), "items[0].quantity"},
				new String[] {body(item(product, "1.0001", "1")), "items[0].quantity"},
				new String[] {body(item(product, "1", "-1")), "items[0].clientUnitPriceCents"},
				new String[] {body(item("nope", "1", "1")), "items[0].productId"},
				new String[] {"{\"storeId\":\"nope\",\"paymentMethod\":\"CASH\",\"items\":[" + item(product, "1", "1") + "]}",
						"storeId"});
		for (String[] testCase : cases) {
			mockMvc.perform(recordSale(testCase[0], "k").with(staff("OWNER")))
					.andExpect(status().isBadRequest())
					.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
					.andExpect(jsonPath("$.details[0]").value(testCase[1]));
		}
		mockMvc.perform(recordSale("{\"paymentMethod\":\"CARD\",\"items\":[" + item(product, "1", "1") + "]}", "k")
						.with(staff("OWNER")))
				.andExpect(status().isBadRequest());
		mockMvc.perform(get(SALES).param("limit", "101").with(staff("OWNER")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("limit"));
		mockMvc.perform(get(SALES).param("cursor", "nope").with(staff("OWNER")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("cursor"));
		verifyNoInteractions(recordSale, saleQuery);
	}

	@Test
	void businessRejectionsUseTheirOwnCodes() throws Exception {
		when(recordSale.record(any(), any(), any(), any(), eq("mismatch"), any()))
				.thenThrow(new PriceMismatchException(List.of("items[0].clientUnitPriceCents")));
		when(recordSale.record(any(), any(), any(), any(), eq("draft"), any()))
				.thenThrow(new ProductNotForSaleException(List.of("items[0].productId")));
		when(recordSale.record(any(), any(), any(), any(), eq("down"), any()))
				.thenThrow(new CatalogUnavailableException());
		String request = body(item(PRODUCT_ID.toString(), "1", "125"));

		mockMvc.perform(recordSale(request, "mismatch").with(staff("CASHIER")))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("PRICE_MISMATCH"))
				.andExpect(jsonPath("$.details[0]").value("items[0].clientUnitPriceCents"));
		mockMvc.perform(recordSale(request, "draft").with(staff("CASHIER")))
				.andExpect(status().isUnprocessableEntity())
				.andExpect(jsonPath("$.code").value("PRODUCT_NOT_FOR_SALE"));
		mockMvc.perform(recordSale(request, "down").with(staff("CASHIER")))
				.andExpect(status().isServiceUnavailable())
				.andExpect(jsonPath("$.code").value("CATALOG_UNAVAILABLE"));

		UUID missing = UUID.randomUUID();
		when(saleQuery.get(TENANT_ID, missing)).thenThrow(new SaleNotFoundException());
		mockMvc.perform(get(SALES + "/" + missing).with(staff("OWNER")))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NOT_FOUND"));
		verify(saleQuery).get(TENANT_ID, missing);
	}

	@Test
	void cashierChecksAvailabilityWithTheirOwnTokenAndOtherRolesCannot() throws Exception {
		when(stockAvailability.check(any(), any())).thenReturn(new StockAvailability.Result(
				StockAvailability.Source.FALLBACK,
				List.of(new StockAvailability.ItemAvailability(PRODUCT_ID, null, StockAvailability.Status.UNKNOWN))));
		String body = "{\"items\":[{\"productId\":\"" + PRODUCT_ID + "\",\"quantity\":2.5}]}";
		mockMvc.perform(post(SALES + "/availability").contentType(MediaType.APPLICATION_JSON).content(body)
						.with(staff("CASHIER")))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.source").value("FALLBACK"))
				.andExpect(jsonPath("$.items[0].status").value("UNKNOWN"));
		verify(stockAvailability).check(any(), eq(List.of(new StockAvailability.Item(PRODUCT_ID, new BigDecimal("2.500")))));

		mockMvc.perform(post(SALES + "/availability").contentType(MediaType.APPLICATION_JSON).content(body)
						.with(staff("CUSTOMER")))
				.andExpect(status().isForbidden());
		mockMvc.perform(post(SALES + "/availability").contentType(MediaType.APPLICATION_JSON)
						.content("{\"items\":[{\"productId\":\"nope\",\"quantity\":1}]}").with(staff("OWNER")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("items[0].productId"));
	}
}
