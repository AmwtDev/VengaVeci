package com.vengaveci.identity.adapter.out.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyString;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.vengaveci.identity.domain.PlatformAudit;

class PlatformAuditPersistenceAdapterTests {

	@Test
	void storesOccurredAtAsUtcOffsetDateTimeForPostgres() {
		Object[][] capturedParameters = new Object[1][];
		JdbcTemplate jdbcTemplate = new JdbcTemplate() {
			@Override
			public int update(String sql, Object... args) {
				capturedParameters[0] = args;
				return 1;
			}
		};
		PlatformAuditPersistenceAdapter adapter = new PlatformAuditPersistenceAdapter(jdbcTemplate);
		Instant occurredAt = Instant.parse("2026-01-10T12:34:56.123456Z");
		PlatformAudit audit = new PlatformAudit(
				UUID.randomUUID(),
				"admin-user",
				"CREATE_TENANT",
				UUID.randomUUID(),
				null,
				UUID.randomUUID().toString(),
				occurredAt);

		adapter.insert(audit);

		assertEquals(OffsetDateTime.ofInstant(occurredAt, ZoneOffset.UTC), capturedParameters[0][6]);
	}
}
