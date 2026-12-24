package com.vengaveci.store.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.Test;

class StoreTests {

	@Test
	void newStoreStartsAsDraftAndActivationSetsActive() {
		Store store = Store.create(
				UUID.randomUUID(),
				"Tienda Centro",
				"Quito",
				"Centro",
				"Monday-Friday 09:00-17:00",
				false);

		assertEquals(StoreStatus.DRAFT, store.status());
		assertEquals(StoreStatus.ACTIVE, store.activate().status());
	}

	@Test
	void activationRequiresCommercialNameAndCity() {
		Store store = Store.create(
				UUID.randomUUID(),
				"Tienda Centro",
				"",
				"Centro",
				"09:00-17:00",
				false);

		assertThrows(StoreNotReadyException.class, store::activate);
	}

	@Test
	void activeStoreCannotBeActivatedAgain() {
		Store active = Store.create(
				UUID.randomUUID(),
				"Tienda Centro",
				"Quito",
				"Centro",
				"09:00-17:00",
				false).activate();

		assertThrows(InvalidStateTransitionException.class, active::activate);
	}

	@Test
	void patchKeepsUnsentFieldsAndUpdatesOnlyProvidedValues() {
		Instant createdAt = Instant.now();
		Store original = new Store(
				UUID.randomUUID(),
				UUID.randomUUID(),
				"Tienda Centro",
				"Quito",
				"Centro",
				"09:00-17:00",
				false,
				StoreStatus.ACTIVE,
				createdAt,
				createdAt);

		Store updated = original.update(new StorePatch("Tienda Norte", null, null, null, null));

		assertEquals("Tienda Norte", updated.commercialName());
		assertEquals("Quito", updated.city());
		assertEquals("Centro", updated.neighborhood());
		assertEquals("09:00-17:00", updated.openingHours());
		assertEquals(StoreStatus.ACTIVE, updated.status());
		assertEquals(createdAt, updated.createdAt());
		assertNotEquals(createdAt, updated.updatedAt());
	}
}
