package com.vengaveci.sales;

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

import com.vengaveci.sales.adapter.in.web.ApiErrorResponse;
import com.vengaveci.sales.adapter.in.web.SalesController.AvailabilityItemRequest;
import com.vengaveci.sales.adapter.in.web.SalesController.AvailabilityItemResponse;
import com.vengaveci.sales.adapter.in.web.SalesController.AvailabilityRequest;
import com.vengaveci.sales.adapter.in.web.SalesController.AvailabilityResponse;
import com.vengaveci.sales.adapter.in.web.SalesController.RecordSaleRequest;
import com.vengaveci.sales.adapter.in.web.SalesController.SaleItemRequest;
import com.vengaveci.sales.adapter.in.web.SalesController.SaleLineResponse;
import com.vengaveci.sales.adapter.in.web.SalesController.SaleListResponse;
import com.vengaveci.sales.adapter.in.web.SalesController.SaleResponse;
import com.vengaveci.sales.domain.PaymentMethod;
import com.vengaveci.sales.domain.SaleStatus;

/** The code and contracts/openapi/pos-sales.yaml must describe the same routes and fields. */
class SalesApiContractTests {

	private static Map<?, ?> paths;
	private static Map<?, ?> schemas;

	@BeforeAll
	static void loadContract() throws Exception {
		Path contractPath = Path.of("..", "..", "contracts", "openapi", "pos-sales.yaml")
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
		expected.put("/api/v1/sales", Map.of(
				"post", Set.of("201", "400", "401", "403", "409", "422", "503"),
				"get", Set.of("200", "400", "401", "403")));
		expected.put("/api/v1/sales/availability", Map.of("post", Set.of("200", "400", "401", "403")));
		expected.put("/api/v1/sales/{saleId}", Map.of("get", Set.of("200", "400", "401", "403", "404")));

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
		assertEquals(properties("RecordSaleRequest"), recordComponentNames(RecordSaleRequest.class));
		assertEquals(properties("SaleItemRequest"), recordComponentNames(SaleItemRequest.class));
		assertEquals(properties("AvailabilityRequest"), recordComponentNames(AvailabilityRequest.class));
		assertEquals(properties("AvailabilityItemRequest"), recordComponentNames(AvailabilityItemRequest.class));
		assertEquals(Set.of("paymentMethod", "items"), required("RecordSaleRequest"));
		assertEquals(Set.of("productId", "quantity", "clientUnitPriceCents"), required("SaleItemRequest"));
	}

	@Test
	void responseRecordsMatchTheResponseSchemas() {
		Map<String, Class<?>> responses = Map.of(
				"Sale", SaleResponse.class,
				"SaleLine", SaleLineResponse.class,
				"SaleList", SaleListResponse.class,
				"AvailabilityResult", AvailabilityResponse.class,
				"AvailabilityItem", AvailabilityItemResponse.class,
				"Error", ApiErrorResponse.class);
		responses.forEach((schema, type) -> {
			assertEquals(required(schema), recordComponentNames(type), schema);
			assertEquals(properties(schema), required(schema), schema);
		});
	}

	@Test
	void enumerationsMatchTheDomain() {
		assertEquals(enumNames(PaymentMethod.class), Set.copyOf(list(map(schemas.get("PaymentMethod")).get("enum"))));
		assertEquals(enumNames(SaleStatus.class), Set.copyOf(list(map(schemas.get("SaleStatus")).get("enum"))));
	}

	private static <E extends Enum<E>> Set<String> enumNames(Class<E> type) {
		return Arrays.stream(type.getEnumConstants()).map(Enum::name).collect(Collectors.toSet());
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
