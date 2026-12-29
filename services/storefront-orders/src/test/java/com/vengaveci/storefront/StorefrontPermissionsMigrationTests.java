package com.vengaveci.storefront;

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

/** Order items and history are append-only for the service user, and nothing can be deleted. */
@Testcontainers
class StorefrontPermissionsMigrationTests {

	private static final String SERVICE_USER = "storefront_service";
	private static final String SERVICE_PASSWORD = "storefront-service-test-password";
	private static final String INSUFFICIENT_PRIVILEGE = "42501";
	private static final String CHECK_VIOLATION = "23514";
	private static final String UNIQUE_VIOLATION = "23505";
	private static final String TENANT = "'11111111-1111-1111-1111-111111111111'";
	private static final String STORE = "'22222222-2222-2222-2222-222222222222'";
	private static final String ORDER = "'33333333-3333-3333-3333-333333333333'";
	private static final String PROMOTION = "'44444444-4444-4444-4444-444444444444'";
	private static final String NEW_ORDER = "INSERT INTO pickup_order (id, tenant_id, store_id, customer_id, status, "
			+ "total_cents, pickup_by, idempotency_key, request_hash, correlation_id, created_at, updated_at) VALUES ";

	@Container
	private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

	@Test
	void serviceUserKeepsOrdersAndTheSchemaEnforcesItsRules() throws SQLException {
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
			statement.executeUpdate("INSERT INTO published_promotion VALUES (" + PROMOTION + ", " + TENANT + ", "
					+ STORE + ", 'Canasta', '[]', 765, now(), now() + interval '1 day', now(), NULL)");
			statement.executeUpdate("INSERT INTO processed_event VALUES (gen_random_uuid(), 'PromotionPublished.v1', "
					+ "now())");
			statement.executeUpdate(NEW_ORDER + "(" + ORDER + ", " + TENANT + ", " + STORE + ", 'customer-1', "
					+ "'CREATED', 765, now() + interval '1 day', 'k1', repeat('a', 64), 'c1', now(), now())");
			statement.executeUpdate("INSERT INTO pickup_order_item VALUES (" + ORDER + ", 1, " + PROMOTION
					+ ", 'Canasta', 765)");
			assertEquals(1, statement.executeUpdate("UPDATE published_promotion SET order_id = " + ORDER));
			assertEquals(1, statement.executeUpdate("UPDATE pickup_order SET status = 'CONFIRMED'"));
			statement.executeUpdate("INSERT INTO pickup_order_status_change (order_id, from_status, to_status, "
					+ "changed_by, changed_at) VALUES (" + ORDER + ", 'CREATED', 'CONFIRMED', 'cashier', now())");
			statement.executeUpdate("INSERT INTO storefront_outbox (event_id, tenant_id, event_type, aggregate_type, "
					+ "aggregate_id, envelope, occurred_at) VALUES (gen_random_uuid(), " + TENANT
					+ ", 'OrderCreated.v1', 'PickupOrder', " + ORDER + ", '{}', now())");
			assertEquals(1, statement.executeUpdate("UPDATE storefront_outbox SET published_at = now()"));

			for (String forbidden : new String[] {
					"DELETE FROM published_promotion",
					"DELETE FROM processed_event",
					"DELETE FROM pickup_order",
					"UPDATE pickup_order_item SET price_cents = 1",
					"DELETE FROM pickup_order_item",
					"UPDATE pickup_order_status_change SET to_status = 'PICKED_UP'",
					"DELETE FROM pickup_order_status_change",
					"DELETE FROM storefront_outbox",
					"TRUNCATE pickup_order"}) {
				assertEquals(INSUFFICIENT_PRIVILEGE,
						assertThrows(SQLException.class, () -> statement.executeUpdate(forbidden)).getSQLState(),
						forbidden);
			}

			assertEquals(UNIQUE_VIOLATION, assertThrows(SQLException.class, () -> statement.executeUpdate(
					NEW_ORDER + "(gen_random_uuid(), " + TENANT + ", " + STORE + ", 'customer-1', 'CREATED', 1, "
							+ "now(), 'k1', repeat('b', 64), 'c2', now(), now())")).getSQLState());
			for (String invalid : new String[] {
					NEW_ORDER + "(gen_random_uuid(), " + TENANT + ", " + STORE + ", 'customer-1', 'SHIPPED', 1, "
							+ "now(), 'k2', repeat('a', 64), 'c', now(), now())",
					NEW_ORDER + "(gen_random_uuid(), " + TENANT + ", " + STORE + ", 'customer-1', 'CREATED', 0, "
							+ "now(), 'k3', repeat('a', 64), 'c', now(), now())",
					"INSERT INTO pickup_order_item VALUES (" + ORDER + ", 21, " + PROMOTION + ", 'x', 1)",
					"INSERT INTO published_promotion VALUES (gen_random_uuid(), " + TENANT + ", " + STORE
							+ ", 'x', '[]', 0, now(), now() + interval '1 day', now(), NULL)"}) {
				assertEquals(CHECK_VIOLATION,
						assertThrows(SQLException.class, () -> statement.executeUpdate(invalid)).getSQLState(),
						invalid);
			}
		}
	}
}
