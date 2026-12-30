package com.vengaveci.analytics;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import com.vengaveci.analytics.adapter.in.web.ApiErrorResponse;
import com.vengaveci.analytics.adapter.in.web.AnalyticsContractTypes;

/** The code and contracts/openapi/analytics-audit.yaml must describe the same routes and fields. */
class AnalyticsApiContractTests {

	private static Map<?, ?> paths;
	private static Map<?, ?> schemas;

	@BeforeAll
	static void loadContract() throws Exception {
		Path contractPath = Path.of("..", "..", "contracts", "openapi", "analytics-audit.yaml")
				.toAbsolutePath()
				.normalize();
		try (InputStream input = Files.newInputStream(contractPath)) {
			Map<?, ?> contract = new Yaml().load(input);
			paths = map(contract.get("paths"));
			schemas = map(map(contract.get("components")).get("schemas"));
		}
	}

	@Test
	void routesMethodsAndStatusesMatchTheController() {
		Map<String, Map<String, Set<String>>> expected = new LinkedHashMap<>();
		expected.put("/api/v1/analytics/daily", Map.of("get", Set.of("200", "400", "401", "403")));
		expected.put("/api/v1/analytics/rebuild", Map.of("post", Set.of("200", "401", "403")));
		expected.put("/api/v1/audit/events", Map.of("get", Set.of("200", "400", "401", "403")));

		assertEquals(expected.keySet(), paths.keySet());
		expected.forEach((path, operations) -> {
			Map<?, ?> pathItem = map(paths.get(path));
			assertEquals(operations.keySet(), pathItem.keySet(), path);
			operations.forEach((method, statuses) -> assertEquals(
					statuses,
					map(map(pathItem.get(method)).get("responses")).keySet(),
					method + " " + path));
		});
	}

	@Test
	void responseRecordsMatchTheResponseSchemas() {
		Map<String, Class<?>> responses = Map.of(
				"DailyReport", AnalyticsContractTypes.DAILY_REPORT,
				"DailyMetrics", AnalyticsContractTypes.DAILY_METRICS,
				"Totals", AnalyticsContractTypes.TOTALS,
				"RebuildResult", AnalyticsContractTypes.REBUILD,
				"AuditEventList", AnalyticsContractTypes.AUDIT_EVENT_LIST,
				"AuditEvent", AnalyticsContractTypes.AUDIT_EVENT,
				"Error", ApiErrorResponse.class);
		responses.forEach((schema, type) -> {
			assertEquals(required(schema), recordComponentNames(type), schema);
			assertEquals(properties(schema), required(schema), schema);
		});
	}

	private static Set<String> properties(String schema) {
		return map(map(schemas.get(schema)).get("properties")).keySet().stream()
				.map(Object::toString)
				.collect(Collectors.toSet());
	}

	private static Set<String> required(String schema) {
		return list(map(schemas.get(schema)).get("required")).stream()
				.map(Object::toString)
				.collect(Collectors.toSet());
	}

	private static Set<String> recordComponentNames(Class<?> type) {
		return Arrays.stream(type.getRecordComponents())
				.map(component -> component.getName())
				.collect(Collectors.toSet());
	}

	private static Map<?, ?> map(Object value) {
		return (Map<?, ?>) value;
	}

	private static List<?> list(Object value) {
		return (List<?>) value;
	}
}
