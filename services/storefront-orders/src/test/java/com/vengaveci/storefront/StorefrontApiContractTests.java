package com.vengaveci.storefront;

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

import com.vengaveci.storefront.adapter.in.web.ApiErrorResponse;
import com.vengaveci.storefront.adapter.in.web.OrdersController.OrderItemRequest;
import com.vengaveci.storefront.adapter.in.web.OrdersController.OrderItemResponse;
import com.vengaveci.storefront.adapter.in.web.OrdersController.OrderListResponse;
import com.vengaveci.storefront.adapter.in.web.OrdersController.OrderResponse;
import com.vengaveci.storefront.adapter.in.web.OrdersController.PlaceOrderRequest;
import com.vengaveci.storefront.adapter.in.web.OrdersController.StatusChangeRequest;
import com.vengaveci.storefront.adapter.in.web.StorefrontController.StorePromotionItemResponse;
import com.vengaveci.storefront.adapter.in.web.StorefrontController.StorePromotionListResponse;
import com.vengaveci.storefront.adapter.in.web.StorefrontController.StorePromotionResponse;
import com.vengaveci.storefront.domain.OrderStatus;

/** The code and contracts/openapi/storefront-orders.yaml must describe the same routes and fields. */
class StorefrontApiContractTests {

	private static Map<?, ?> paths;
	private static Map<?, ?> schemas;

	@BeforeAll
	static void loadContract() throws Exception {
		Path contractPath = Path.of("..", "..", "contracts", "openapi", "storefront-orders.yaml")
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
		Set<String> read = Set.of("200", "400", "401", "403", "404");
		Map<String, Map<String, Set<String>>> expected = new LinkedHashMap<>();
		expected.put("/api/v1/stores/{storeId}/promotions", Map.of("get", Set.of("200", "400")));
		expected.put("/api/v1/orders", Map.of(
				"post", Set.of("201", "400", "401", "403", "409", "422"),
				"get", Set.of("200", "400", "401", "403")));
		expected.put("/api/v1/orders/{orderId}", Map.of("get", read));
		expected.put("/api/v1/orders/{orderId}/status", Map.of("patch", Set.of("200", "400", "401", "403", "404", "409")));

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
		assertEquals(properties("PlaceOrderRequest"), recordComponentNames(PlaceOrderRequest.class));
		assertEquals(properties("OrderItemRequest"), recordComponentNames(OrderItemRequest.class));
		assertEquals(properties("StatusChangeRequest"), recordComponentNames(StatusChangeRequest.class));
		assertEquals(Set.of("items"), required("PlaceOrderRequest"));
		assertEquals(Set.of("promotionId"), required("OrderItemRequest"));
		assertEquals(Set.of("status"), required("StatusChangeRequest"));
	}

	@Test
	void responseRecordsMatchTheResponseSchemas() {
		Map<String, Class<?>> responses = Map.of(
				"Order", OrderResponse.class,
				"OrderItem", OrderItemResponse.class,
				"OrderList", OrderListResponse.class,
				"StorePromotion", StorePromotionResponse.class,
				"StorePromotionItem", StorePromotionItemResponse.class,
				"StorePromotionList", StorePromotionListResponse.class,
				"Error", ApiErrorResponse.class);
		responses.forEach((schema, type) -> {
			assertEquals(required(schema), recordComponentNames(type), schema);
			assertEquals(properties(schema), required(schema), schema);
		});
	}

	@Test
	void statusesMatchTheDomain() {
		assertEquals(Arrays.stream(OrderStatus.values()).map(Enum::name).collect(Collectors.toSet()),
				Set.copyOf(list(map(schemas.get("OrderStatus")).get("enum"))));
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
