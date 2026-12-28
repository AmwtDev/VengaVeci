package com.vengaveci.catalog;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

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

import com.vengaveci.catalog.adapter.in.web.ApiErrorResponseWriter;
import com.vengaveci.catalog.adapter.in.web.ApiExceptionHandler;
import com.vengaveci.catalog.adapter.in.web.CallerTenantResolver;
import com.vengaveci.catalog.adapter.in.web.CatalogAccess;
import com.vengaveci.catalog.adapter.in.web.CatalogReferenceController;
import com.vengaveci.catalog.adapter.in.web.ProductController;
import com.vengaveci.catalog.application.exception.ProductAccessDeniedException;
import com.vengaveci.catalog.application.usecase.CatalogReferenceUseCase;
import com.vengaveci.catalog.application.usecase.NewProduct;
import com.vengaveci.catalog.application.usecase.ProductUseCase;
import com.vengaveci.catalog.application.usecase.RecordRejectedCatalogAccessUseCase;
import com.vengaveci.catalog.domain.CatalogOperation;
import com.vengaveci.catalog.domain.Product;
import com.vengaveci.catalog.domain.UnitOfMeasure;

@WebMvcTest(
		value = {ProductController.class, CatalogReferenceController.class},
		properties = {
				"spring.cloud.config.enabled=false",
				"spring.cloud.discovery.enabled=false",
				"eureka.client.enabled=false",
				"spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost/realms/vengaveci",
				"spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost/realms/vengaveci/certs"
		})
@Import({
		CatalogSecurityConfiguration.class,
		ApiErrorResponseWriter.class,
		ApiExceptionHandler.class,
		CallerTenantResolver.class,
		CatalogAccess.class
})
class CatalogControllerSecurityTests {

	private static final UUID TENANT_ID = UUID.randomUUID();
	private static final String PRODUCTS = "/api/v1/catalog/products";

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private ProductUseCase productUseCase;

	@MockitoBean
	private CatalogReferenceUseCase referenceUseCase;

	@MockitoBean
	private RecordRejectedCatalogAccessUseCase recordRejectedAccess;

	@MockitoBean
	private JwtDecoder catalogJwtDecoder;

	private static RequestPostProcessor staff(String role) {
		return jwt()
				.jwt(token -> token.subject(role.toLowerCase() + "-1").claim("tenant_id", TENANT_ID.toString()))
				.authorities(new SimpleGrantedAuthority("ROLE_" + role));
	}

	private static List<MockHttpServletRequestBuilder> ownerOnlyCalls() {
		UUID productId = UUID.randomUUID();
		return List.of(
				get("/api/v1/catalog/templates"),
				post(PRODUCTS).contentType(MediaType.APPLICATION_JSON).content("{\"priceCents\":1}"),
				patch(PRODUCTS + "/" + productId).contentType(MediaType.APPLICATION_JSON).content("{}"),
				post(PRODUCTS + "/" + productId + "/publication"),
				post(PRODUCTS + "/" + productId + "/withdrawal"));
	}

	@Test
	void unauthenticatedRequestUsesSharedErrorShape() throws Exception {
		mockMvc.perform(get(PRODUCTS))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"))
				.andExpect(jsonPath("$.details").isArray())
				.andExpect(jsonPath("$.correlationId").isNotEmpty())
				.andExpect(jsonPath("$.timestamp").isNotEmpty());
	}

	@Test
	void cashierCannotEditTheCatalog() throws Exception {
		for (MockHttpServletRequestBuilder call : ownerOnlyCalls()) {
			mockMvc.perform(call.with(staff("CASHIER")))
					.andExpect(status().isForbidden())
					.andExpect(jsonPath("$.code").value("FORBIDDEN"));
		}
		verifyNoInteractions(productUseCase);
	}

	@Test
	void cashierReadsTheTenantsProductsAndCategories() throws Exception {
		when(productUseCase.list(TENANT_ID, null, null)).thenReturn(List.of());
		when(referenceUseCase.categories()).thenReturn(List.of());

		mockMvc.perform(get(PRODUCTS).with(staff("CASHIER"))).andExpect(status().isOk());
		mockMvc.perform(get("/api/v1/catalog/categories").with(staff("CASHIER"))).andExpect(status().isOk());
		verify(productUseCase).list(TENANT_ID, null, null);
	}

	@Test
	void adminSaasAndCustomerAreDeniedEverywhere() throws Exception {
		for (String role : List.of("ADMIN_SAAS", "CUSTOMER")) {
			mockMvc.perform(get(PRODUCTS).with(staff(role))).andExpect(status().isForbidden());
			mockMvc.perform(get("/api/v1/catalog/categories").with(staff(role))).andExpect(status().isForbidden());
		}
	}

	@Test
	void ownerWithoutTenantClaimIsForbidden() throws Exception {
		mockMvc.perform(get(PRODUCTS).with(jwt().authorities(new SimpleGrantedAuthority("ROLE_OWNER"))))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
		mockMvc.perform(get("/api/v1/catalog/categories")
						.with(jwt().authorities(new SimpleGrantedAuthority("ROLE_CASHIER"))))
				.andExpect(status().isForbidden());
		verifyNoInteractions(productUseCase, referenceUseCase);
	}

	@Test
	void bodyCannotSelectTenant() throws Exception {
		Product created = Product.create(TENANT_ID, null, "BAKERY", "Pan", null, UnitOfMeasure.UNIT, 25);
		when(productUseCase.create(eq(TENANT_ID), any())).thenReturn(created);

		mockMvc.perform(post(PRODUCTS)
						.with(staff("OWNER"))
						.contentType(MediaType.APPLICATION_JSON)
						.content("""
								{"categoryCode":"BAKERY","name":"Pan","unitOfMeasure":"UNIT","priceCents":25,
								 "tenantId":"00000000-0000-0000-0000-000000000001"}
								"""))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.tenantId").value(TENANT_ID.toString()))
				.andExpect(jsonPath("$.status").value("DRAFT"))
				.andExpect(jsonPath("$.templateId").isEmpty());

		verify(productUseCase).create(
				TENANT_ID, new NewProduct(null, "BAKERY", "Pan", null, UnitOfMeasure.UNIT, 25));
	}

	@Test
	void invalidValuesAreValidationErrorsNamingTheField() throws Exception {
		mockMvc.perform(post(PRODUCTS).with(staff("OWNER")).contentType(MediaType.APPLICATION_JSON)
						.content("{\"categoryCode\":\"BAKERY\",\"name\":\"Pan\",\"unitOfMeasure\":\"UNIT\"}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
				.andExpect(jsonPath("$.details[0]").value("priceCents"));
		mockMvc.perform(post(PRODUCTS).with(staff("OWNER")).contentType(MediaType.APPLICATION_JSON)
						.content("{\"name\":\"Pan\",\"priceCents\":-1}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("priceCents"));
		mockMvc.perform(post(PRODUCTS).with(staff("OWNER")).contentType(MediaType.APPLICATION_JSON)
						.content("{\"name\":\"Pan\",\"unitOfMeasure\":\"BOX\",\"priceCents\":1}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("unitOfMeasure"));
		mockMvc.perform(post(PRODUCTS).with(staff("OWNER")).contentType(MediaType.APPLICATION_JSON)
						.content("{\"templateId\":\"not-a-uuid\",\"priceCents\":1}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("templateId"));
		mockMvc.perform(post(PRODUCTS).with(staff("OWNER")).contentType(MediaType.APPLICATION_JSON)
						.content("{\"name\":\"   \",\"priceCents\":1}"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("name"));
		mockMvc.perform(get(PRODUCTS).param("status", "draft").with(staff("OWNER")))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("status"));
		verify(productUseCase, never()).create(any(), any());
	}

	@Test
	void crossTenantAccessStaysForbiddenWhenTheAuditCannotBeWritten() throws Exception {
		UUID productId = UUID.randomUUID();
		ProductAccessDeniedException rejection = new ProductAccessDeniedException(
				productId, TENANT_ID, UUID.randomUUID(), CatalogOperation.READ_PRODUCT);
		when(productUseCase.get(productId, TENANT_ID)).thenThrow(rejection);
		doThrow(new IllegalStateException("audit store unavailable"))
				.when(recordRejectedAccess).execute(any(), any(), any());

		mockMvc.perform(get(PRODUCTS + "/{productId}", productId)
						.header("X-Correlation-Id", "correlation-1")
						.with(staff("OWNER")))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));

		verify(recordRejectedAccess).execute(rejection, "owner-1", "correlation-1");
	}
}
