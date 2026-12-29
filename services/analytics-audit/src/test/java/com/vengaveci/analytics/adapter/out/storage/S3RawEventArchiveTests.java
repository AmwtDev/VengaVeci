package com.vengaveci.analytics.adapter.out.storage;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import com.vengaveci.analytics.domain.ReceivedEvent;

class S3RawEventArchiveTests {

	@Test
	void keysArePartitionedForAthenaAndHideTheTenant() {
		UUID tenant = UUID.fromString("11111111-1111-1111-1111-111111111111");
		UUID eventId = UUID.fromString("22222222-2222-2222-2222-222222222222");
		ReceivedEvent event = new ReceivedEvent(eventId, tenant, "SaleRecorded.v1", 1, "Sale", "s-1", "pos-sales",
				null, Instant.parse("2026-12-30T02:00:00Z"), "{}");

		String key = S3RawEventArchive.key(event);

		assertEquals("raw-events/event_date=2026-12-29/tenant_hash=" + S3RawEventArchive.tenantHash(tenant)
				+ "/event_type=SaleRecorded.v1/" + eventId + ".json", key);
		assertEquals(16, S3RawEventArchive.tenantHash(tenant).length());
		assertFalse(key.contains(tenant.toString()));
		assertNotEquals(S3RawEventArchive.tenantHash(tenant), S3RawEventArchive.tenantHash(UUID.randomUUID()));
	}
}
