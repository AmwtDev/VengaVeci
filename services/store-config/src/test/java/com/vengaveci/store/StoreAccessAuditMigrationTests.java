package com.vengaveci.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

@Testcontainers
class StoreAccessAuditMigrationTests {

	private static final String SERVICE_USER = "store_service";
	private static final String SERVICE_PASSWORD = "store-service-test-password";
	private static final String INSUFFICIENT_PRIVILEGE = "42501";

	@Container
	private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

	@Test
	void serviceUserCanAppendAndReadButNotChangeTheAudit() throws SQLException {
		// Mirrors infra/kubernetes/qa/bootstrap-app-role.sql: new tables are writable by default.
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
			assertEquals(1, statement.executeUpdate("""
					INSERT INTO store_access_audit VALUES (
						gen_random_uuid(), 'owner', gen_random_uuid(), gen_random_uuid(),
						gen_random_uuid(), 'READ_STORE', 'correlation', now())
					"""));
			statement.executeQuery("SELECT * FROM store_access_audit").close();
			for (String forbidden : List.of(
					"UPDATE store_access_audit SET operation = 'X'",
					"DELETE FROM store_access_audit",
					"TRUNCATE store_access_audit")) {
				SQLException exception = assertThrows(
						SQLException.class, () -> statement.execute(forbidden), forbidden);
				assertEquals(INSUFFICIENT_PRIVILEGE, exception.getSQLState(), forbidden);
			}
		}
	}
}
