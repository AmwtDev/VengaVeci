package com.vengaveci.waste;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Map;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** Expenses and waste are append-only for the service user; only evidence metadata and the outbox change. */
@Testcontainers
class WastePermissionsMigrationTests {

	private static final String SERVICE_USER = "waste_service";
	private static final String SERVICE_PASSWORD = "waste-service-test-password";
	private static final String INSUFFICIENT_PRIVILEGE = "42501";
	private static final String CHECK_VIOLATION = "23514";
	private static final String UNIQUE_VIOLATION = "23505";
	private static final String TENANT = "'11111111-1111-1111-1111-111111111111'";
	private static final String WASTE = "'22222222-2222-2222-2222-222222222222'";
	private static final String PRODUCT = "'44444444-4444-4444-4444-444444444444'";

	@Container
	private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

	@Test
	void serviceUserAppendsRecordsAndTheSchemaEnforcesItsRules() throws SQLException {
		// Mirrors the QA bootstrap: new tables are writable by default for the application role.
		try (Connection connection = POSTGRES.createConnection("");
				Statement statement = connection.createStatement()) {
			statement.execute("CREATE ROLE " + SERVICE_USER + " LOGIN PASSWORD '" + SERVICE_PASSWORD + "'");
			statement.execute("ALTER DEFAULT PRIVILEGES IN SCHEMA public "
					+ "GRANT SELECT, INSERT, UPDATE, DELETE ON TABLES TO " + SERVICE_USER);
		}
		Flyway.configure()
				.dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
				.locations("classpath:db/migration")
				.placeholders(Map.of("service_db_user", SERVICE_USER))
				.load()
				.migrate();

		try (Connection connection =
						DriverManager.getConnection(POSTGRES.getJdbcUrl(), SERVICE_USER, SERVICE_PASSWORD);
				Statement statement = connection.createStatement()) {
			statement.executeUpdate("INSERT INTO expense (id, tenant_id, category, amount_cents, expense_date, "
					+ "idempotency_key, request_hash, recorded_by, correlation_id, created_at) VALUES "
					+ "(gen_random_uuid(), " + TENANT + ", 'RENT', 30000, current_date, 'k1', repeat('a', 64), "
					+ "'owner', 'c1', now())");
			statement.executeUpdate("INSERT INTO waste_record (id, tenant_id, occurred_at, request_hash, recorded_by, "
					+ "correlation_id, created_at) VALUES (" + WASTE + ", " + TENANT + ", now(), repeat('a', 64), "
					+ "'cashier', 'c1', now())");
			statement.executeUpdate("INSERT INTO waste_item VALUES (" + WASTE + ", " + TENANT + ", 1, " + PRODUCT
					+ ", 2.5, 'EXPIRED')");
			statement.executeUpdate("INSERT INTO evidence_object VALUES (gen_random_uuid(), " + TENANT + ", " + WASTE
					+ ", 'evidence/abc', 'image/jpeg', 'PENDING_UPLOAD', NULL, now(), NULL)");
			assertEquals(1, statement.executeUpdate("UPDATE evidence_object SET status = 'UPLOADED'"));
			statement.executeUpdate("INSERT INTO waste_outbox (event_id, tenant_id, event_type, aggregate_type, "
					+ "aggregate_id, envelope, occurred_at) VALUES (gen_random_uuid(), " + TENANT
					+ ", 'WasteRecorded.v1', 'WasteRecord', " + WASTE + ", '{}', now())");
			assertEquals(1, statement.executeUpdate("UPDATE waste_outbox SET published_at = now()"));

			for (String forbidden : new String[] {
					"UPDATE expense SET amount_cents = 1",
					"DELETE FROM expense",
					"UPDATE waste_record SET note = 'x'",
					"DELETE FROM waste_record",
					"UPDATE waste_item SET quantity = 1",
					"DELETE FROM waste_item",
					"DELETE FROM evidence_object",
					"DELETE FROM waste_outbox",
					"TRUNCATE expense"}) {
				assertEquals(INSUFFICIENT_PRIVILEGE,
						assertThrows(SQLException.class, () -> statement.executeUpdate(forbidden)).getSQLState(),
						forbidden);
			}

			assertEquals(UNIQUE_VIOLATION, assertThrows(SQLException.class, () -> statement.executeUpdate(
					"INSERT INTO expense (id, tenant_id, category, amount_cents, expense_date, idempotency_key, "
							+ "request_hash, recorded_by, correlation_id, created_at) VALUES (gen_random_uuid(), "
							+ TENANT + ", 'RENT', 1, current_date, 'k1', repeat('b', 64), 'owner', 'c2', now())"))
					.getSQLState());
			for (String invalid : new String[] {
					"INSERT INTO expense (id, tenant_id, category, amount_cents, expense_date, request_hash, "
							+ "recorded_by, correlation_id, created_at) VALUES (gen_random_uuid(), " + TENANT
							+ ", 'OTHER', 1, current_date, repeat('a', 64), 'owner', 'c', now())",
					"INSERT INTO expense (id, tenant_id, category, amount_cents, expense_date, request_hash, "
							+ "recorded_by, correlation_id, created_at) VALUES (gen_random_uuid(), " + TENANT
							+ ", 'RENT', 0, current_date, repeat('a', 64), 'owner', 'c', now())",
					"INSERT INTO waste_item VALUES (" + WASTE + ", " + TENANT + ", 2, " + PRODUCT + ", 0, 'EXPIRED')",
					"INSERT INTO waste_item VALUES (" + WASTE + ", " + TENANT + ", 3, " + PRODUCT + ", 1, 'LOST')"}) {
				assertEquals(CHECK_VIOLATION,
						assertThrows(SQLException.class, () -> statement.executeUpdate(invalid)).getSQLState(),
						invalid);
			}
		}
	}
}
