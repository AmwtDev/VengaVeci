package com.vengaveci.analytics;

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

import java.time.Instant;
import java.time.LocalDate;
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

import com.vengaveci.analytics.adapter.in.web.ApiErrorResponseWriter;
import com.vengaveci.analytics.adapter.in.web.ApiExceptionHandler;
import com.vengaveci.analytics.adapter.in.web.CallerTenantResolver;
import com.vengaveci.analytics.application.exception.InvalidRequestException;
import com.vengaveci.analytics.application.usecase.AnalyticsQueryUseCase;
import com.vengaveci.analytics.application.usecase.AnalyticsQueryUseCase.DailyReport;
import com.vengaveci.analytics.domain.AuditEntry;
import com.vengaveci.analytics.domain.DailyMetrics;
import com.vengaveci.analytics.domain.Page;

@WebMvcTest(
		properties = {
				"spring.cloud.config.enabled=false",
				"spring.cloud.discovery.enabled=false",
				"eureka.client.enabled=false",
				"spring.security.oauth2.resourceserver.jwt.issuer-uri=http://localhost/realms/vengaveci",
				"spring.security.oauth2.resourceserver.jwt.jwk-set-uri=http://localhost/realms/vengaveci/certs"
		})
@Import({
		AnalyticsSecurityConfiguration.class,
		ApiErrorResponseWriter.class,
		ApiExceptionHandler.class,
		CallerTenantResolver.class
})
class AnalyticsControllerSecurityTests {

	private static final UUID TENANT_ID = UUID.randomUUID();
	private static final UUID OTHER_TENANT = UUID.randomUUID();
	private static final LocalDate DAY = LocalDate.parse("2026-12-29");
	private static final String DAILY = "/api/v1/analytics/daily?from=2026-12-29&to=2026-12-29&tenantId=" + OTHER_TENANT;

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private AnalyticsQueryUseCase analytics;

	@MockitoBean
	private JwtDecoder analyticsJwtDecoder;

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

	@Test
	void anOwnerReadsTheIndicatorsOfTheTokensTenant() throws Exception {
		DailyMetrics day = new DailyMetrics(DAY, 2, 500, 1, 3, 1, 1, 765, 0, 2);
		when(analytics.daily(TENANT_ID, DAY, DAY)).thenReturn(new DailyReport(DAY, DAY, List.of(day),
				new DailyMetrics(null, 2, 500, 1, 3, 1, 1, 765, 0, 2)));

		mockMvc.perform(get(DAILY).with(caller("OWNER", TENANT_ID)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.days[0].date").value("2026-12-29"))
				.andExpect(jsonPath("$.days[0].salesTotalCents").value(500))
				.andExpect(jsonPath("$.totals.ordersPickedUpTotalCents").value(765))
				.andExpect(jsonPath("$.totals.date").doesNotExist());
		verify(analytics).daily(TENANT_ID, DAY, DAY);
	}

	@Test
	void onlyOwnersWithAValidTenantGetIn() throws Exception {
		mockMvc.perform(get(DAILY))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
		for (String role : List.of("CASHIER", "CUSTOMER", "ADMIN_SAAS")) {
			mockMvc.perform(get(DAILY).with(caller(role, TENANT_ID))).andExpect(status().isForbidden());
			mockMvc.perform(post("/api/v1/analytics/rebuild").with(caller(role, TENANT_ID)))
					.andExpect(status().isForbidden());
			mockMvc.perform(get("/api/v1/audit/events").with(caller(role, TENANT_ID)))
					.andExpect(status().isForbidden());
		}
		mockMvc.perform(get(DAILY).with(caller("OWNER", null)))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("FORBIDDEN"));
		verifyNoInteractions(analytics);
	}

	@Test
	void badQueriesNameTheField() throws Exception {
		mockMvc.perform(get("/api/v1/analytics/daily?to=2026-12-29").with(caller("OWNER", TENANT_ID)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("from"));
		mockMvc.perform(get("/api/v1/analytics/daily?from=2026-12-29&to=29-12-2026").with(caller("OWNER", TENANT_ID)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("to"));
		mockMvc.perform(get("/api/v1/audit/events?eventType=sale").with(caller("OWNER", TENANT_ID)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("eventType"));
		mockMvc.perform(get("/api/v1/audit/events?limit=201").with(caller("OWNER", TENANT_ID)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("limit"));
		mockMvc.perform(get("/api/v1/audit/events?cursor=0").with(caller("OWNER", TENANT_ID)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.details[0]").value("cursor"));

		when(analytics.daily(eq(TENANT_ID), any(), any())).thenThrow(new InvalidRequestException(List.of("to")));
		mockMvc.perform(get("/api/v1/analytics/daily?from=2026-12-29&to=2026-12-28").with(caller("OWNER", TENANT_ID)))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_ERROR"))
				.andExpect(jsonPath("$.details[0]").value("to"));
	}

	@Test
	void auditTrailAndRebuildUseTheTokensTenant() throws Exception {
		AuditEntry entry = new AuditEntry(7, UUID.randomUUID(), "SaleRecorded.v1", "Sale", "s-1", "pos-sales", null,
				Instant.parse("2026-12-29T15:00:00Z"), Instant.parse("2026-12-29T15:00:01Z"));
		when(analytics.entries(TENANT_ID, "SaleRecorded.v1", null, 50)).thenReturn(new Page<>(List.of(entry), 7L));
		mockMvc.perform(get("/api/v1/audit/events?eventType=SaleRecorded.v1&tenantId=" + OTHER_TENANT)
						.with(caller("OWNER", TENANT_ID)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.items[0].eventType").value("SaleRecorded.v1"))
				.andExpect(jsonPath("$.items[0].correlationId").doesNotExist())
				.andExpect(jsonPath("$.nextCursor").value("7"));

		when(analytics.rebuild(TENANT_ID)).thenReturn(3);
		mockMvc.perform(post("/api/v1/analytics/rebuild").with(caller("OWNER", TENANT_ID)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.days").value(3));
	}
}
