package com.vengaveci.inventory;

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

import com.vengaveci.inventory.adapter.in.web.ApiErrorResponse;
import com.vengaveci.inventory.adapter.in.web.InventoryController.BalanceListResponse;
import com.vengaveci.inventory.adapter.in.web.InventoryController.BalanceResponse;
import com.vengaveci.inventory.adapter.in.web.InventoryController.CreateReceiptRequest;
import com.vengaveci.inventory.adapter.in.web.InventoryController.KardexResponse;
import com.vengaveci.inventory.adapter.in.web.InventoryController.MovementResponse;
import com.vengaveci.inventory.adapter.in.web.InventoryController.ReceiptLineRequest;
import com.vengaveci.inventory.adapter.in.web.InventoryController.ReceiptResponse;
import com.vengaveci.inventory.adapter.in.web.InventoryController.ReceivedLotResponse;
import com.vengaveci.inventory.domain.MovementType;

/** The code and contracts/openapi/inventory-kardex.yaml must describe the same routes and fields. */
class InventoryApiContractTests {

	private static Map<?, ?> paths;
	private static Map<?, ?> schemas;

	@BeforeAll
	static void loadContract() throws Exception {
		Path contractPath = Path.of("..", "..", "contracts", "openapi", "inventory-kardex.yaml")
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
		expected.put("/api/v1/inventory/receipts", Map.of("post", Set.of("201", "400", "401", "403", "409")));
		expected.put("/api/v1/inventory/kardex", Map.of("get", Set.of("200", "400", "401", "403")));
		expected.put("/api/v1/inventory/balances", Map.of("get", Set.of("200", "400", "401", "403")));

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
		assertEquals(properties("CreateReceiptRequest"), recordComponentNames(CreateReceiptRequest.class));
		assertEquals(properties("ReceiptLineRequest"), recordComponentNames(ReceiptLineRequest.class));
		assertEquals(Set.of("items"), required("CreateReceiptRequest"));
		assertEquals(Set.of("productId", "quantity", "unitCostCents"), required("ReceiptLineRequest"));
	}

	@Test
	void responseRecordsMatchTheResponseSchemas() {
		Map<String, Class<?>> responses = Map.of(
				"StockReceipt", ReceiptResponse.class,
				"ReceivedLot", ReceivedLotResponse.class,
				"Kardex", KardexResponse.class,
				"Movement", MovementResponse.class,
				"Balance", BalanceResponse.class,
				"BalanceList", BalanceListResponse.class,
				"Error", ApiErrorResponse.class);
		responses.forEach((schema, type) -> {
			assertEquals(required(schema), recordComponentNames(type), schema);
			assertEquals(properties(schema), required(schema), schema);
		});
	}

	@Test
	void movementTypesMatchTheDomain() {
		assertEquals(
				Arrays.stream(MovementType.values()).map(Enum::name).collect(Collectors.toSet()),
				Set.copyOf(list(map(schemas.get("MovementType")).get("enum"))));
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
