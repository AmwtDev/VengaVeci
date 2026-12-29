package com.vengaveci.analytics;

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

/** The audit trail is append-only for the service user; the derived read model can be replaced. */
@Testcontainers
class AnalyticsPermissionsMigrationTests {

	private static final String SERVICE_USER = "analytics_service";
	private static final String SERVICE_PASSWORD = "analytics-service-test-password";
	private static final String INSUFFICIENT_PRIVILEGE = "42501";
	private static final String CHECK_VIOLATION = "23514";
	private static final String UNIQUE_VIOLATION = "23505";
	private static final String TENANT = "'11111111-1111-1111-1111-111111111111'";
	private static final String EVENT = "'22222222-2222-2222-2222-222222222222'";
	private static final String NEW_EVENT = "INSERT INTO audit_event (event_id, tenant_id, event_type, schema_version, "
			+ "aggregate_type, aggregate_id, producer, occurred_at, business_date, received_at, envelope) VALUES ";
	private static final String NEW_METRIC = "INSERT INTO daily_metric VALUES (" + TENANT
			+ ", current_date, 1, 250, 0, 0, 0, 0, 0, 0, 0, now())";

	@Container
	private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

	@Test
	void serviceUserAppendsTheTrailAndReplacesTheReadModel() throws SQLException {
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
			statement.executeUpdate(NEW_EVENT + "(" + EVENT + ", " + TENANT + ", 'SaleRecorded.v1', 1, 'Sale', 's-1', "
					+ "'pos-sales', now(), current_date, now(), '{}')");
			statement.executeUpdate(NEW_METRIC);
			assertEquals(1, statement.executeUpdate("UPDATE daily_metric SET sales_count = 2"));
			assertEquals(1, statement.executeUpdate("DELETE FROM daily_metric"));

			for (String forbidden : new String[] {
					"UPDATE audit_event SET event_type = 'X.v1'",
					"DELETE FROM audit_event",
					"TRUNCATE audit_event"}) {
				assertEquals(INSUFFICIENT_PRIVILEGE,
						assertThrows(SQLException.class, () -> statement.executeUpdate(forbidden)).getSQLState(),
						forbidden);
			}
			assertEquals(UNIQUE_VIOLATION, assertThrows(SQLException.class, () -> statement.executeUpdate(
					NEW_EVENT + "(" + EVENT + ", " + TENANT + ", 'SaleRecorded.v1', 1, 'Sale', 's-1', 'pos-sales', "
							+ "now(), current_date, now(), '{}')")).getSQLState());
			for (String invalid : new String[] {
					NEW_EVENT + "(gen_random_uuid(), " + TENANT + ", 'SaleRecorded.v1', 0, 'Sale', 's-1', 'pos-sales', "
							+ "now(), current_date, now(), '{}')",
					NEW_METRIC.replace(", 1, 250,", ", -1, 250,")}) {
				assertEquals(CHECK_VIOLATION,
						assertThrows(SQLException.class, () -> statement.executeUpdate(invalid)).getSQLState(),
						invalid);
			}
		}
	}
}
