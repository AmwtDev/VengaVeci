package com.vengaveci.promotions;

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

import com.vengaveci.promotions.adapter.in.web.ApiErrorResponse;
import com.vengaveci.promotions.adapter.in.web.PromotionsController.ApprovalRequest;
import com.vengaveci.promotions.adapter.in.web.PromotionsController.PromotionListResponse;
import com.vengaveci.promotions.adapter.in.web.PromotionsController.PromotionResponse;
import com.vengaveci.promotions.adapter.in.web.PromotionsController.RejectionRequest;
import com.vengaveci.promotions.domain.PromotionStatus;

/** The code and contracts/openapi/promotion-rules.yaml must describe the same routes and fields. */
class PromotionsApiContractTests {

	private static Map<?, ?> paths;
	private static Map<?, ?> schemas;

	@BeforeAll
	static void loadContract() throws Exception {
		Path contractPath = Path.of("..", "..", "contracts", "openapi", "promotion-rules.yaml")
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
		Set<String> read = Set.of("200", "400", "401", "403", "404");
		Map<String, Map<String, Set<String>>> expected = new LinkedHashMap<>();
		expected.put("/api/v1/promotions", Map.of("get", Set.of("200", "400", "401", "403")));
		expected.put("/api/v1/promotions/{promotionId}", Map.of("get", read));
		expected.put("/api/v1/promotions/{promotionId}/approval",
				Map.of("post", Set.of("200", "400", "401", "403", "404", "409", "422")));
		expected.put("/api/v1/promotions/{promotionId}/rejection",
				Map.of("post", Set.of("200", "400", "401", "403", "404", "409")));
		expected.put("/api/v1/promotions/{promotionId}/publication",
				Map.of("post", Set.of("200", "400", "401", "403", "404", "409")));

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
		assertEquals(properties("ApprovalRequest"), recordComponentNames(ApprovalRequest.class));
		assertEquals(properties("RejectionRequest"), recordComponentNames(RejectionRequest.class));
		assertEquals(Set.of("storeId"), required("ApprovalRequest"));
		assertEquals(Set.of("reason"), required("RejectionRequest"));
	}

	@Test
	void responseRecordsMatchTheResponseSchemas() {
		Map<String, Class<?>> responses = Map.of(
				"Promotion", PromotionResponse.class,
				"PromotionList", PromotionListResponse.class,
				"Error", ApiErrorResponse.class);
		responses.forEach((schema, type) -> {
			assertEquals(required(schema), recordComponentNames(type), schema);
			assertEquals(properties(schema), required(schema), schema);
		});
	}

	@Test
	void statusesMatchTheDomain() {
		assertEquals(Arrays.stream(PromotionStatus.values()).map(Enum::name).collect(Collectors.toSet()),
				Set.copyOf(list(map(schemas.get("PromotionStatus")).get("enum"))));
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
