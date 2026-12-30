package com.vengaveci.storefront;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import com.vengaveci.storefront.adapter.in.web.ApiErrorResponseWriter;
import com.vengaveci.storefront.adapter.in.web.ApiExceptionHandler;
import com.vengaveci.storefront.adapter.in.web.CallerTenantResolver;
import com.vengaveci.storefront.adapter.in.web.OrdersAccess;
import com.vengaveci.storefront.adapter.in.web.OrdersController;
import com.vengaveci.storefront.adapter.in.web.StorefrontController;
import com.vengaveci.storefront.application.exception.IdempotencyKeyReusedException;
import com.vengaveci.storefront.application.exception.OrderNotFoundException;
import com.vengaveci.storefront.application.usecase.OrderLifecycleUseCase;
import com.vengaveci.storefront.application.usecase.OrderQueryUseCase;
import com.vengaveci.storefront.application.usecase.OrderQueryUseCase.Viewer;
import com.vengaveci.storefront.application.usecase.PlaceOrderUseCase;
import com.vengaveci.storefront.application.usecase.Recorded;
import com.vengaveci.storefront.application.usecase.StorefrontUseCase;
import com.vengaveci.storefront.domain.OrderItem;
import com.vengaveci.storefront.domain.OrderRuleException;
import com.vengaveci.storefront.domain.OrderRuleException.Reason;
import com.vengaveci.storefront.domain.OrderStatus;
import com.vengaveci.storefront.domain.PickupOrder;
import com.vengaveci.storefront.domain.PublishedPromotion;

@WebMvcTest(
		value = {OrdersController.class, StorefrontController.class},
		properties = {
				"spring.cloud.config.enabled=false",
				"spring.cloud.discovery.enabled=false",
				"eureka.client.enabled=false",
				"spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost/realms/vengaveci",
				"spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost/realms/vengaveci/certs"
		})
@Import({
		StorefrontSecurityConfiguration.class,
		ApiErrorResponseWriter.class,
		ApiExceptionHandler.class,
		CallerTenantResolver.class,
		OrdersAccess.class
})
class StorefrontControllerSecurityTests {

	private static final UUID TENANT_ID = UUID.randomUUID();
	private static final UUID OTHER_TENANT = UUID.randomUUID();
	private static final UUID STORE_ID = UUID.randomUUID();
	private static final UUID ORDER_ID = UUID.randomUUID();
	private static final UUID PROMOTION_ID = UUID.randomUUID();
	private static final Instant NOW = Instant.parse("2026-12-29T15:00:00Z");
	private static final String ORDERS = "/api/v1/orders";

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private PlaceOrderUseCase placeOrder;

	@MockitoBean
	private OrderLifecycleUseCase lifecycle;

	@MockitoBean
	private OrderQueryUseCase query;

	@MockitoBean
	private StorefrontUseCase storefront;

	@MockitoBean
	private JwtDecoder storefrontJwtDecoder;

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

	private static PickupOrder order(OrderStatus status) {
		return new PickupOrder(ORDER_ID, TENANT_ID, STORE_ID, "customer-1", status,
				List.of(new OrderItem(1, PROMOTION_ID, "Canasta", 765)), 765, NOW.plusSeconds(86_400), "c1", NOW, NOW);
	}

	private static String orderBody(String promotionId) {
		return "{\"items\":[{\"promotionId\":\"" + promotionId + "\"}],\"tenantId\":\"" + OTHER_TENANT + "\"}";
	}

	@Test
	void storePromotionsArePublicAndOrdersNeedAToken() throws Exception {
		when(storefront.availablePromotions(STORE_ID)).thenReturn(List.of(new PublishedPromotion(PROMOTION_ID,
				TENANT_ID, STORE_ID, "Canasta", List.of(new PublishedPromotion.Item(UUID.randomUUID(),
						new BigDecimal("2.000"))), 765, NOW, NOW.plusSeconds(60), NOW, null)));
		mockMvc.perform(get("/api/v1/stores/" + STORE_ID + "/promotions"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].promotionId").value(PROMOTION_ID.toString()))
				.andExpect(jsonPath("$.items[0].pickupOnly").value(true))
				.andExpect(jsonPath("$.items[0].tenantId").doesNotExist());
		mockMvc.perform(get("/api/v1/stores/not-a-uuid/promotions"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("storeId"));

		mockMvc.perform(get(ORDERS))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
				.andExpect(jsonPath("$.correlationId").isNotEmpty());
	}

	@Test
	void onlyCustomersPlaceOrdersAndTheCustomerIsTheTokenSubject() throws Exception {
		for (String role : List.of("OWNER", "CASHIER", "ADMIN_SAAS")) {
			mockMvc.perform(post(ORDERS).with(caller(role, TENANT_ID)).header("Idempotency-Key", "k1")
							.contentType(MediaType.APPLICATION_JSON).content(orderBody(PROMOTION_ID.toString())))
					.andExpect(status().isForbidden());
		}
		verifyNoInteractions(placeOrder);

		mockMvc.perform(post(ORDERS).with(caller("CUSTOMER", null))
						.contentType(MediaType.APPLICATION_JSON).content(orderBody(PROMOTION_ID.toString())))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("Idempotency-Key"));

		when(query.now()).thenReturn(NOW);
		when(placeOrder.place(eq("customer-1"), any(), eq("web:0001"), eq(List.of(PROMOTION_ID))))
				.thenReturn(new Recorded<>(order(OrderStatus.CREATED), false));
		mockMvc.perform(post(ORDERS).with(caller("CUSTOMER", null)).header("Idempotency-Key", "web:0001")
						.contentType(MediaType.APPLICATION_JSON).content(orderBody(PROMOTION_ID.toString())))
				.andExpect(status().isCreated())
				.andExpect(header().string("Idempotent-Replayed", "false"))
				.andExpect(jsonPath("$.tenantId").value(TENANT_ID.toString()))
				.andExpect(jsonPath("$.status").value("CREATED"));
	}

	@Test
	void customersReadTheirOwnOrdersAndStaffTheirTenantsFromTheToken() throws Exception {
		when(query.now()).thenReturn(NOW);
		when(query.get(new Viewer.Customer("customer-1"), ORDER_ID)).thenReturn(order(OrderStatus.CREATED));
		mockMvc.perform(get(ORDERS + "/" + ORDER_ID).with(caller("CUSTOMER", OTHER_TENANT)))
				.andExpect(status().isOk());

		when(query.get(new Viewer.Staff(TENANT_ID), ORDER_ID)).thenReturn(order(OrderStatus.CREATED));
		mockMvc.perform(get(ORDERS + "/" + ORDER_ID).with(caller("CASHIER", TENANT_ID)))
				.andExpect(status().isOk());

		when(query.get(new Viewer.Staff(OTHER_TENANT), ORDER_ID)).thenThrow(new OrderNotFoundException());
		mockMvc.perform(get(ORDERS + "/" + ORDER_ID).with(caller("OWNER", OTHER_TENANT)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NOT_FOUND"));

		mockMvc.perform(get(ORDERS).with(caller("OWNER", null))).andExpect(status().isForbidden());
		mockMvc.perform(get(ORDERS).with(caller("ADMIN_SAAS", null))).andExpect(status().isForbidden());
	}

	@Test
	void onlyStaffChangeStatusAndRuleViolationsMapToTheirCodes() throws Exception {
		String confirm = "{\"status\":\"CONFIRMED\",\"tenantId\":\"" + OTHER_TENANT + "\"}";
		mockMvc.perform(patch(ORDERS + "/" + ORDER_ID + "/status").with(caller("CUSTOMER", null))
						.contentType(MediaType.APPLICATION_JSON).content(confirm))
				.andExpect(status().isForbidden());
		verifyNoInteractions(lifecycle);

		when(query.now()).thenReturn(NOW);
		when(lifecycle.changeStatus(eq(TENANT_ID), eq(ORDER_ID), eq(OrderStatus.CONFIRMED), eq("cashier-1"), any()))
				.thenReturn(order(OrderStatus.CONFIRMED));
		mockMvc.perform(patch(ORDERS + "/" + ORDER_ID + "/status").with(caller("CASHIER", TENANT_ID))
						.contentType(MediaType.APPLICATION_JSON).content(confirm))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CONFIRMED"));
		verify(lifecycle).changeStatus(eq(TENANT_ID), eq(ORDER_ID), eq(OrderStatus.CONFIRMED), eq("cashier-1"),
				any());

		mockMvc.perform(patch(ORDERS + "/" + ORDER_ID + "/status").with(caller("OWNER", TENANT_ID))
						.contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"SOMEDAY\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("status"));

		Object[][] cases = {
				{new OrderRuleException(Reason.MULTIPLE_STORES, List.of("items")), 422, "MULTIPLE_STORES"},
				{new OrderRuleException(Reason.PROMOTION_UNAVAILABLE, List.of("items[0].promotionId")), 409,
						"PROMOTION_UNAVAILABLE"},
				{new IdempotencyKeyReusedException(), 409, "IDEMPOTENCY_KEY_REUSED"}};
		for (Object[] testCase : cases) {
			when(placeOrder.place(eq("customer-1"), any(), eq("k9"), any())).thenThrow((Exception) testCase[0]);
			mockMvc.perform(post(ORDERS).with(caller("CUSTOMER", null)).header("Idempotency-Key", "k9")
							.contentType(MediaType.APPLICATION_JSON).content(orderBody(PROMOTION_ID.toString())))
					.andExpect(status().is((int) testCase[1]))
					.andExpect(jsonPath("$.code").value((String) testCase[2]));
		}
		Object[][] transitions = {
				{new OrderRuleException(Reason.INVALID_TRANSITION, List.of("status")), "INVALID_ORDER_TRANSITION"},
				{new OrderRuleException(Reason.ORDER_EXPIRED, List.of()), "ORDER_EXPIRED"}};
		for (Object[] testCase : transitions) {
			when(lifecycle.changeStatus(eq(TENANT_ID), eq(ORDER_ID), eq(OrderStatus.PICKED_UP), any(), any()))
					.thenThrow((Exception) testCase[0]);
			mockMvc.perform(patch(ORDERS + "/" + ORDER_ID + "/status").with(caller("OWNER", TENANT_ID))
							.contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"PICKED_UP\"}"))
					.andExpect(status().isConflict())
					.andExpect(jsonPath("$.code").value((String) testCase[1]));
		}
	}
}
