package com.vengaveci.inventory;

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

/** The service user appends to the ledger and never edits or deletes a movement, lot, or receipt. */
@Testcontainers
class InventoryPermissionsMigrationTests {

	private static final String SERVICE_USER = "inventory_service";
	private static final String SERVICE_PASSWORD = "inventory-service-test-password";
	private static final String INSUFFICIENT_PRIVILEGE = "42501";
	private static final String CHECK_VIOLATION = "23514";
	private static final String UNIQUE_VIOLATION = "23505";
	private static final String TENANT = "'11111111-1111-1111-1111-111111111111'";
	private static final String RECEIPT = "'22222222-2222-2222-2222-222222222222'";
	private static final String LOT = "'33333333-3333-3333-3333-333333333333'";
	private static final String PRODUCT = "'44444444-4444-4444-4444-444444444444'";

	@Container
	private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

	@Test
	void serviceUserAppendsToTheLedgerAndTheSchemaEnforcesItsRules() throws SQLException {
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
			statement.executeUpdate("INSERT INTO stock_receipt VALUES (" + RECEIPT + ", " + TENANT
					+ ", 'k1', repeat('a', 64), NULL, now(), 'owner', 'c1', now())");
			statement.executeUpdate("INSERT INTO inventory_lot VALUES (" + LOT + ", " + TENANT + ", " + RECEIPT
					+ ", 1, " + PRODUCT + ", 2.5, 95, NULL, now(), now())");
			statement.executeUpdate("INSERT INTO inventory_movement (id, tenant_id, product_id, lot_id, "
					+ "movement_type, quantity_delta, balance_after, unit_cost_cents, reference_type, reference_id, "
					+ "occurred_at, recorded_at, correlation_id) VALUES (gen_random_uuid(), " + TENANT + ", "
					+ PRODUCT + ", " + LOT + ", 'RECEIPT', 2.5, 2.5, 95, 'STOCK_RECEIPT', 'r1', now(), now(), 'c1')");
			statement.executeUpdate("INSERT INTO inventory_balance VALUES (" + TENANT + ", " + PRODUCT
					+ ", 2.5, 1, now())");
			assertEquals(1, statement.executeUpdate("UPDATE inventory_balance SET on_hand = 3"));
			statement.executeUpdate("INSERT INTO inventory_outbox (id, tenant_id, event_type, aggregate_type, "
					+ "aggregate_id, envelope, occurred_at) VALUES (gen_random_uuid(), " + TENANT
					+ ", 'StockReceived.v1', 'StockReceipt', " + RECEIPT + ", '{}', now())");
			assertEquals(1, statement.executeUpdate("UPDATE inventory_outbox SET published_at = now()"));

			for (String forbidden : new String[] {
					"UPDATE inventory_movement SET quantity_delta = 100",
					"DELETE FROM inventory_movement",
					"UPDATE inventory_lot SET unit_cost_cents = 1",
					"DELETE FROM inventory_lot",
					"UPDATE stock_receipt SET supplier_reference = 'x'",
					"DELETE FROM stock_receipt",
					"DELETE FROM inventory_balance",
					"DELETE FROM inventory_outbox",
					"TRUNCATE inventory_movement"}) {
				assertEquals(INSUFFICIENT_PRIVILEGE,
						assertThrows(SQLException.class, () -> statement.executeUpdate(forbidden)).getSQLState(),
						forbidden);
			}

			statement.executeUpdate("INSERT INTO processed_event VALUES (gen_random_uuid(), " + TENANT
					+ ", 'SaleRecorded.v1', now())");
			assertEquals(INSUFFICIENT_PRIVILEGE, assertThrows(SQLException.class,
					() -> statement.executeUpdate("DELETE FROM processed_event")).getSQLState());
			assertEquals(INSUFFICIENT_PRIVILEGE, assertThrows(SQLException.class,
					() -> statement.executeUpdate("UPDATE processed_event SET event_type = 'x'")).getSQLState());

			assertEquals(UNIQUE_VIOLATION, assertThrows(SQLException.class, () -> statement.executeUpdate(
					"INSERT INTO stock_receipt VALUES (gen_random_uuid(), " + TENANT
							+ ", 'k1', repeat('b', 64), NULL, now(), 'owner', 'c2', now())")).getSQLState());
			assertEquals(CHECK_VIOLATION, assertThrows(SQLException.class, () -> statement.executeUpdate(
					"INSERT INTO inventory_movement (id, tenant_id, product_id, lot_id, movement_type, "
							+ "quantity_delta, balance_after, reference_type, reference_id, occurred_at, "
							+ "recorded_at, correlation_id) VALUES (gen_random_uuid(), " + TENANT + ", " + PRODUCT
							+ ", NULL, 'RECEIPT', 1, 1, 'STOCK_RECEIPT', 'r2', now(), now(), 'c1')")).getSQLState());
			assertEquals(CHECK_VIOLATION, assertThrows(SQLException.class, () -> statement.executeUpdate(
					"INSERT INTO inventory_lot VALUES (gen_random_uuid(), " + TENANT + ", " + RECEIPT
							+ ", 2, " + PRODUCT + ", 0, 95, NULL, now(), now())")).getSQLState());
		}
	}
}
