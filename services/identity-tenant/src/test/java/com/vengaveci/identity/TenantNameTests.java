package com.vengaveci.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

import com.vengaveci.identity.domain.TenantName;

class TenantNameTests {

	@Test
	void trimsSpacesAndNormalizesCaseForUniqueness() {
		TenantName first = new TenantName(" Tienda Sol ");
		TenantName duplicate = new TenantName("tienda sol");

		assertEquals("Tienda Sol", first.value());
		assertTrue(first.conflictsWith(duplicate));
		assertFalse(first.conflictsWith(new TenantName("Tienda Luna")));
	}

	@Test
	void validatesLengthAfterTrimming() {
		assertThrows(IllegalArgumentException.class, () -> new TenantName(" A "));
		assertThrows(IllegalArgumentException.class, () -> new TenantName("x".repeat(101)));
	}
}
