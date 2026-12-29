package com.vengaveci.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

import org.flywaydb.core.api.exception.FlywayValidateException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.testcontainers.containers.Container.ExecResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.utility.MountableFile;

/** Starts the service against roles created by the same script that QA uses. */
@Testcontainers
class SchemaMigrationTests {

	private static final String DATABASE = "inventory";
	private static final String MIGRATION_USER = "inventory_migrator";
	private static final String SERVICE_USER = "inventory_app";
	private static final String OTHER_SERVICE_USER = "identity_app";
	private static final String PASSWORD = "schema-migration-test-password";
	private static final String INSUFFICIENT_PRIVILEGE = "42501";
	private static final Path MIGRATIONS = Path.of("src", "main", "resources", "db", "migration");

	@Container
	private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
			.withCopyFileToContainer(
					MountableFile.forHostPath(Path.of(
							"..", "..", "infra", "kubernetes", "qa", "bootstrap-app-role.sql")
							.toAbsolutePath().normalize()),
					"/bootstrap-app-role.sql");

	@BeforeEach
	void createEmptyDatabases() throws Exception {
		for (String database : List.of(DATABASE, "identity")) {
			psql("postgres", "--command=DROP DATABASE IF EXISTS " + database + " WITH (FORCE)");
			psql("postgres", "--command=CREATE DATABASE " + database);
			psql(
					database,
					"--set=migration_role=" + database + "_migrator",
					"--set=migration_password=" + PASSWORD,
					"--set=service_role=" + database + "_app",
					"--set=service_password=" + PASSWORD,
					"--file=/bootstrap-app-role.sql");
		}
	}

	@Test
	void emptyDatabaseIsMigratedOnceAndASecondStartChangesNothing() throws Exception {
		startAndStop();
		List<String> history = history();
		assertEquals(migrationFiles().size(), history.size());
		assertTrue(history.get(0).startsWith("1|"), history.get(0));
		assertTrue(history.stream().allMatch(row -> row.endsWith("|t")), history.toString());

		startAndStop();
		assertEquals(history, history());
	}

	@Test
	void alteredMigrationStopsTheServiceFromStarting() throws Exception {
		startAndStop();
		execute(MIGRATION_USER, "UPDATE flyway_schema_history SET checksum = checksum + 1 WHERE version = '1'");

		FlywayValidateException failure = validationFailure();
		assertTrue(failure.getMessage().contains("checksum mismatch"), failure.getMessage());
	}

	@Test
	void productionStartsOnTheExpectedSchemaWithoutMigrationCredentials() throws Exception {
		startAndStop();
		List<String> history = history();

		startAndStop("production");
		assertEquals(history, history());
	}

	@Test
	void productionRefusesASchemaNewerThanTheCode() throws Exception {
		startAndStop();
		execute(MIGRATION_USER, """
				INSERT INTO flyway_schema_history (
					installed_rank, version, description, type, script, checksum,
					installed_by, execution_time, success
				) VALUES (999, '999', 'future', 'SQL', 'V999__future.sql', 1, 'pipeline', 1, true)
				""");

		FlywayValidateException failure = validationFailure("production");
		assertTrue(failure.getMessage().contains("999"), failure.getMessage());
	}

	@Test
	void productionRefusesASchemaOlderThanTheCodeAndDoesNotMigrateIt() throws Exception {
		startAndStop();
		execute(MIGRATION_USER, "DELETE FROM flyway_schema_history WHERE version = '5'");
		List<String> history = history();

		validationFailure("production");
		assertEquals(history, history());
	}

	@Test
	void serviceUserCannotRewriteTheHistoryAndOtherServiceUserCannotReadAnyTable() throws Exception {
		startAndStop();
		assertDenied(SERVICE_USER, "DELETE FROM flyway_schema_history");
		assertDenied(SERVICE_USER, "UPDATE flyway_schema_history SET success = false");
		assertDenied(SERVICE_USER, "CREATE TABLE unmanaged (id INT)");

		List<String> tables = query(
				MIGRATION_USER, "SELECT tablename FROM pg_tables WHERE schemaname = 'public'");
		assertTrue(tables.contains("inventory_movement"), tables.toString());
		for (String table : tables) {
			assertDenied(OTHER_SERVICE_USER, "SELECT * FROM " + table);
		}
	}

	@Test
	void migrationFilesFollowTheNamingRuleAndHoldNoCredentials() throws IOException {
		for (Path file : migrationFiles()) {
			assertTrue(file.getFileName().toString().matches("V\\d+__[a-z0-9_]+\\.sql"), file.toString());
			assertFalse(
					Files.readString(file).toLowerCase().matches("(?s).*(password|secret).*"), file.toString());
		}
	}

	private static void startAndStop(String... profiles) {
		start(profiles).close();
	}

	private static ConfigurableApplicationContext start(String... profiles) {
		List<String> arguments = new ArrayList<>(List.of(
				"--server.port=0",
				"--DB_URL=" + databaseUrl(),
				"--DB_USERNAME=" + SERVICE_USER,
				"--DB_PASSWORD=" + PASSWORD,
				"--KEYCLOAK_ISSUER_URI=http://localhost/realms/vengaveci",
				"--KEYCLOAK_JWK_SET_URI=http://localhost/realms/vengaveci/certs",
				"--KAFKA_BOOTSTRAP_SERVERS=localhost:1",
				"--INVENTORY_GRPC_PORT=0",
				"--inventory.events.enabled=false",
				"--inventory.outbox.relay.enabled=false",
				"--inventory.risk.enabled=false",
				"--EUREKA_SERVER_URL=",
				"--eureka.client.enabled=false",
				"--spring.cloud.discovery.enabled=false"));
		if (profiles.length == 0) {
			arguments.add("--DB_MIGRATION_USERNAME=" + MIGRATION_USER);
			arguments.add("--DB_MIGRATION_PASSWORD=" + PASSWORD);
		}
		return new SpringApplicationBuilder(InventoryKardexApplication.class)
				.profiles(profiles)
				.run(arguments.toArray(String[]::new));
	}

	private static FlywayValidateException validationFailure(String... profiles) {
		Throwable failure = assertThrows(Exception.class, () -> startAndStop(profiles));
		while (failure != null && !(failure instanceof FlywayValidateException)) {
			failure = failure.getCause();
		}
		assertTrue(failure != null, "The service must fail because of schema validation.");
		return (FlywayValidateException) failure;
	}

	private static List<Path> migrationFiles() throws IOException {
		try (Stream<Path> files = Files.list(MIGRATIONS)) {
			return files.toList();
		}
	}

	private static List<String> history() throws SQLException {
		return query(MIGRATION_USER, """
				SELECT concat_ws('|', version, checksum, installed_on, success)
				FROM flyway_schema_history ORDER BY installed_rank
				""");
	}

	private static void assertDenied(String user, String sql) {
		SQLException exception = assertThrows(SQLException.class, () -> execute(user, sql), user + ": " + sql);
		assertEquals(INSUFFICIENT_PRIVILEGE, exception.getSQLState(), user + ": " + sql);
	}

	private static void execute(String user, String sql) throws SQLException {
		try (Connection connection = DriverManager.getConnection(databaseUrl(), user, PASSWORD);
				Statement statement = connection.createStatement()) {
			statement.execute(sql);
		}
	}

	private static List<String> query(String user, String sql) throws SQLException {
		try (Connection connection = DriverManager.getConnection(databaseUrl(), user, PASSWORD);
				Statement statement = connection.createStatement();
				ResultSet rows = statement.executeQuery(sql)) {
			List<String> values = new ArrayList<>();
			while (rows.next()) {
				values.add(rows.getString(1));
			}
			return values;
		}
	}

	private static String databaseUrl() {
		return "jdbc:postgresql://" + POSTGRES.getHost() + ":" + POSTGRES.getMappedPort(5432) + "/" + DATABASE;
	}

	private static void psql(String database, String... arguments) throws Exception {
		List<String> command = new ArrayList<>(List.of(
				"psql", "--set=ON_ERROR_STOP=1", "--username=" + POSTGRES.getUsername(), "--dbname=" + database));
		command.addAll(List.of(arguments));
		ExecResult result = POSTGRES.execInContainer(command.toArray(String[]::new));
		assertEquals(0, result.getExitCode(), result.getStderr());
	}
}
