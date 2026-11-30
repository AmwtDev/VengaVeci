package com.vengaveci.stores.adapter.out.persistence;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.DayOfWeek;
import java.time.LocalTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import com.vengaveci.stores.domain.OpeningHour;
import com.vengaveci.stores.domain.Store;

@DataJpaTest
@ActiveProfiles("local")
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(StorePersistenceAdapter.class)
@Testcontainers(disabledWithoutDocker = true)
class StorePersistenceAdapterTests {

	@Container
	static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

	@Autowired
	private StorePersistenceAdapter storePersistenceAdapter;

	@DynamicPropertySource
	static void configureDatasource(DynamicPropertyRegistry registry) {
		registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
		registry.add("spring.datasource.username", POSTGRES::getUsername);
		registry.add("spring.datasource.password", POSTGRES::getPassword);
	}

	@Test
	void persistsStoreAndOpeningHoursAndScopesLookupByOwner() {
		Store saved = storePersistenceAdapter.save(Store.create(
				"owner-1",
				"tenant-1",
				"Veci Market",
				"Bogotá",
				"Chapinero",
				List.of(new OpeningHour(DayOfWeek.MONDAY, LocalTime.of(9, 0), LocalTime.of(17, 0))),
				true));

		assertEquals("owner-1", saved.ownerId());
		assertEquals("tenant-1", saved.tenantId());
		assertEquals(1, saved.openingHours().size());
		assertTrue(storePersistenceAdapter.findByTenantId("tenant-1").isPresent());
		assertTrue(storePersistenceAdapter.findByIdAndTenantId(saved.id(), "another-tenant").isEmpty());
		assertTrue(storePersistenceAdapter.findByIdAndTenantId(UUID.randomUUID(), "tenant-1").isEmpty());

		Store updated = storePersistenceAdapter.save(saved.update(
				"Veci Market Centro",
				"Bogotá",
				"La Candelaria",
				List.of(new OpeningHour(DayOfWeek.TUESDAY, LocalTime.of(10, 0), LocalTime.of(18, 0))),
				false));

		assertEquals(saved.id(), updated.id());
		assertEquals("Veci Market Centro", updated.commercialName());
		assertEquals(DayOfWeek.TUESDAY, updated.openingHours().getFirst().dayOfWeek());
		assertEquals("Veci Market Centro",
				storePersistenceAdapter.findByTenantId("tenant-1").orElseThrow().commercialName());
	}
}
