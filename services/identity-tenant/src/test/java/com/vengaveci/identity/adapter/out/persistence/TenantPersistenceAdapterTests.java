package com.vengaveci.identity.adapter.out.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.vengaveci.identity.domain.Tenant;
import com.vengaveci.identity.domain.TenantStatus;

class TenantPersistenceAdapterTests {

	@Test
	void insertsCreatedAtAsUtcOffsetDateTimeForPostgres() {
		Object[][] capturedParameters = new Object[1][];
		JdbcTemplate jdbcTemplate = new JdbcTemplate() {
			@Override
			public int update(String sql, Object... args) {
				capturedParameters[0] = args;
				return 1;
			}
		};
		TenantPersistenceAdapter adapter = new TenantPersistenceAdapter(null, jdbcTemplate);
		Instant createdAt = Instant.parse("2026-01-10T12:34:56.123456Z");
		Tenant tenant = new Tenant(UUID.randomUUID(), "Tienda Centro", TenantStatus.ACTIVE, createdAt);

		assertTrue(adapter.insertIfNameAvailable(tenant));
		assertEquals(OffsetDateTime.ofInstant(createdAt, ZoneOffset.UTC), capturedParameters[0][3]);
	}
}
