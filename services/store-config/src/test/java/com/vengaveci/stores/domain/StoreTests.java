package com.vengaveci.stores.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;

import org.junit.jupiter.api.Test;

class StoreTests {

	@Test
	void createsDraftStoreWithNormalizedOpeningHours() {
		Store store = Store.create(
				"owner-1",
				"tenant-1",
				" Veci Market ",
				" Bogotá ",
				" Chapinero ",
				List.of(
						new OpeningHour(DayOfWeek.TUESDAY, LocalTime.of(9, 0), LocalTime.of(17, 0)),
						new OpeningHour(DayOfWeek.MONDAY, LocalTime.of(8, 0), LocalTime.of(16, 0))),
				true);

		assertEquals(StoreStatus.DRAFT, store.status());
		assertEquals("tenant-1", store.tenantId());
		assertEquals("Veci Market", store.commercialName());
		assertEquals("Bogotá", store.city());
		assertEquals(DayOfWeek.MONDAY, store.openingHours().getFirst().dayOfWeek());
	}

	@Test
	void rejectsOverlappingOpeningHours() {
		assertThrows(InvalidStoreDataException.class, () -> Store.create(
				"owner-1",
				"tenant-1",
				"Veci Market",
				"Bogotá",
				"Chapinero",
				List.of(
						new OpeningHour(DayOfWeek.MONDAY, LocalTime.of(9, 0), LocalTime.of(13, 0)),
						new OpeningHour(DayOfWeek.MONDAY, LocalTime.of(12, 0), LocalTime.of(17, 0))),
				true));
	}

	@Test
	void activatesOnlyDraftStores() {
		Store draft = Store.create(
				"owner-1", "tenant-1", "Veci Market", "Bogotá", "Chapinero", List.of(), true);

		assertEquals(StoreStatus.ACTIVE, draft.activate().status());
		assertThrows(InvalidStoreStateException.class, () -> draft.activate().activate());
	}
}
