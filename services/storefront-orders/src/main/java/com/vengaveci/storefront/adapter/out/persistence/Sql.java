package com.vengaveci.storefront.adapter.out.persistence;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;

final class Sql {

	private Sql() {
	}

	static OffsetDateTime utc(Instant value) {
		return value == null ? null : OffsetDateTime.ofInstant(value, ZoneOffset.UTC);
	}

	static Instant instant(OffsetDateTime value) {
		return value == null ? null : value.toInstant();
	}
}
