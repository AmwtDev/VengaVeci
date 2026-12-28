package com.vengaveci.waste;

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

import com.vengaveci.waste.adapter.in.web.ApiErrorResponse;
import com.vengaveci.waste.adapter.in.web.ExpenseController.CreateExpenseRequest;
import com.vengaveci.waste.adapter.in.web.ExpenseController.ExpenseListResponse;
import com.vengaveci.waste.adapter.in.web.ExpenseController.ExpenseResponse;
import com.vengaveci.waste.adapter.in.web.WasteController.CreateWasteRequest;
import com.vengaveci.waste.adapter.in.web.WasteController.WasteItemRequest;
import com.vengaveci.waste.adapter.in.web.WasteController.WasteItemResponse;
import com.vengaveci.waste.adapter.in.web.WasteController.WasteListResponse;
import com.vengaveci.waste.adapter.in.web.WasteController.WasteResponse;
import com.vengaveci.waste.domain.ExpenseCategory;
import com.vengaveci.waste.domain.WasteReason;

/** The code and contracts/openapi/expenses-waste.yaml must describe the same routes and fields. */
class WasteApiContractTests {

	private static Map<?, ?> paths;
	private static Map<?, ?> schemas;

	@BeforeAll
	static void loadContract() throws Exception {
		Path contractPath = Path.of("..", "..", "contracts", "openapi", "expenses-waste.yaml")
				.toAbsolutePath()
				.normalize();
		try (InputStream input = Files.newInputStream(contractPath)) {
			Map<?, ?> contract = new Yaml().load(input);
			paths = map(contract.get("paths"));
			schemas = map(map(contract.get("components")).get("schemas"));
		}
	}

	@Test
	void routesMethodsAndStatusesMatchTheControllers() {
		Map<String, Map<String, Set<String>>> expected = new LinkedHashMap<>();
		expected.put("/api/v1/expenses", Map.of(
				"post", Set.of("201", "400", "401", "403", "409"),
				"get", Set.of("200", "400", "401", "403")));
		expected.put("/api/v1/expenses/{expenseId}", Map.of("get", Set.of("200", "400", "401", "403", "404")));
		expected.put("/api/v1/waste", Map.of(
				"post", Set.of("201", "400", "401", "403", "409"),
				"get", Set.of("200", "400", "401", "403")));
		expected.put("/api/v1/waste/{wasteId}", Map.of("get", Set.of("200", "400", "401", "403", "404")));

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
	void requestRecordsMatchTheRequestSchemas() {
		assertEquals(properties("CreateExpenseRequest"), recordComponentNames(CreateExpenseRequest.class));
		assertEquals(Set.of("category", "amountCents", "expenseDate"), required("CreateExpenseRequest"));
		assertEquals(properties("CreateWasteRequest"), recordComponentNames(CreateWasteRequest.class));
		assertEquals(Set.of("items"), required("CreateWasteRequest"));
		assertEquals(properties("WasteItemRequest"), recordComponentNames(WasteItemRequest.class));
		assertEquals(Set.of("productId", "quantity", "reason"), required("WasteItemRequest"));
	}

	@Test
	void responseRecordsMatchTheResponseSchemas() {
		Map<String, Class<?>> responses = Map.of(
				"Expense", ExpenseResponse.class,
				"ExpenseList", ExpenseListResponse.class,
				"WasteRecord", WasteResponse.class,
				"WasteItem", WasteItemResponse.class,
				"WasteList", WasteListResponse.class,
				"Error", ApiErrorResponse.class);
		responses.forEach((schema, type) -> {
			assertEquals(required(schema), recordComponentNames(type), schema);
			assertEquals(properties(schema), required(schema), schema);
		});
	}

	@Test
	void enumsMatchTheDomain() {
		assertEquals(names(ExpenseCategory.values()), Set.copyOf(list(map(schemas.get("ExpenseCategory")).get("enum"))));
		assertEquals(names(WasteReason.values()), Set.copyOf(list(map(schemas.get("WasteReason")).get("enum"))));
	}

	private static Set<Object> names(Enum<?>[] values) {
		return Arrays.stream(values).map(Enum::name).collect(Collectors.toSet());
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
