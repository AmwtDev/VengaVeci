package com.vengaveci.assistant;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

import com.vengaveci.assistant.domain.RiskSignal;

/** A lot of 4 units at 125 cents each that expires on 2026-12-31. */
public final class Fixtures {

	public static final UUID TENANT = UUID.fromString("11111111-1111-1111-1111-111111111111");
	public static final UUID PRODUCT = UUID.fromString("22222222-2222-2222-2222-222222222222");
	public static final UUID LOT = UUID.fromString("33333333-3333-3333-3333-333333333333");

	private Fixtures() {
	}

	public static RiskSignal signal() {
		return signal(UUID.randomUUID(), LocalDate.parse("2026-12-31"));
	}

	public static RiskSignal signal(UUID eventId, LocalDate expiresOn) {
		return new RiskSignal(eventId, TENANT, LOT, PRODUCT, expiresOn, 2, new BigDecimal("4.000"),
				new BigDecimal("0.500"), 125, "corr-1");
	}
}
