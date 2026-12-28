package com.vengaveci.catalog;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.List;
import java.util.Map;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

/** The service user reads global data, never deletes products, and only appends audit records. */
@Testcontainers
class CatalogPermissionsMigrationTests {

	private static final String SERVICE_USER = "catalog_service";
	private static final String SERVICE_PASSWORD = "catalog-service-test-password";
	private static final String INSUFFICIENT_PRIVILEGE = "42501";
	private static final String CHECK_VIOLATION = "23514";
	private static final String UNIQUE_VIOLATION = "23505";

	@Container
	private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

	@Test
	void serviceUserHasOnlyTheGrantedPrivilegesAndTheSchemaEnforcesProductRules() throws SQLException {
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
			try (ResultSet templates = statement.executeQuery("SELECT count(*) FROM product_template")) {
				templates.next();
				assertEquals(19, templates.getInt(1));
			}
			assertEquals(1, statement.executeUpdate("""
					INSERT INTO product VALUES (
						'11111111-1111-1111-1111-111111111111', gen_random_uuid(),
						'b68c2d56-be27-569d-8200-79bffdc21124', 'GROCERIES', 'Arroz', NULL, 'PACKAGE',
						125, 'DRAFT', now(), now())
					"""));
			assertEquals(1, statement.executeUpdate(
					"UPDATE product SET price_cents = 130 WHERE id = '11111111-1111-1111-1111-111111111111'"));
			assertEquals(1, statement.executeUpdate("""
					INSERT INTO catalog_access_audit VALUES (
						gen_random_uuid(), 'owner', gen_random_uuid(), gen_random_uuid(),
						gen_random_uuid(), 'READ_PRODUCT', 'correlation', now())
					"""));

			for (String forbidden : List.of(
					"DELETE FROM product",
					"TRUNCATE product",
					"INSERT INTO category VALUES ('TOYS', 'Juguetes', 70, now())",
					"UPDATE product_template SET name = 'X'",
					"DELETE FROM category",
					"UPDATE catalog_access_audit SET operation = 'X'",
					"DELETE FROM catalog_access_audit")) {
				SQLException exception = assertThrows(
						SQLException.class, () -> statement.execute(forbidden), forbidden);
				assertEquals(INSUFFICIENT_PRIVILEGE, exception.getSQLState(), forbidden);
			}

			assertEquals(CHECK_VIOLATION, assertThrows(SQLException.class, () -> statement.execute(
					"UPDATE product SET status = 'PUBLISHED', price_cents = 0")).getSQLState());
			assertEquals(CHECK_VIOLATION, assertThrows(SQLException.class, () -> statement.execute(
					"UPDATE product SET price_cents = -1")).getSQLState());
		}

		try (Connection connection =
						DriverManager.getConnection(POSTGRES.getJdbcUrl(), SERVICE_USER, SERVICE_PASSWORD);
				Statement statement = connection.createStatement()) {
			SQLException duplicate = assertThrows(SQLException.class, () -> statement.execute("""
					INSERT INTO product (id, tenant_id, category_code, name, unit_of_measure, price_cents,
						status, created_at, updated_at)
					SELECT gen_random_uuid(), tenant_id, 'GROCERIES', 'ARROZ', 'UNIT', 1, 'DRAFT', now(), now()
					FROM product
					"""));
			assertEquals(UNIQUE_VIOLATION, duplicate.getSQLState());
		}
	}
}
