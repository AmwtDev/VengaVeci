package com.vengaveci.sales.domain;

import java.security.SecureRandom;
import java.time.Instant;
import java.util.UUID;

/**
 * UUID version 7 (RFC 9562): the first 48 bits are the Unix time in milliseconds, so the text form of later sales
 * sorts after earlier ones. The sales table uses that order for "newest first" without a second index.
 */
public final class SaleIds {

	private static final SecureRandom RANDOM = new SecureRandom();

	private SaleIds() {
	}

	public static UUID next(Instant now) {
		long millis = now.toEpochMilli();
		long randomA = RANDOM.nextInt(1 << 12);
		long mostSignificant = (millis << 16) | (0x7L << 12) | randomA;
		long leastSignificant = (RANDOM.nextLong() & 0x3FFFFFFFFFFFFFFFL) | 0x8000000000000000L;
		return new UUID(mostSignificant, leastSignificant);
	}
}
