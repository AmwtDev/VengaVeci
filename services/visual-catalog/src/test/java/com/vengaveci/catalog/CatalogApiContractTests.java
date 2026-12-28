package com.vengaveci.catalog;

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

import com.vengaveci.catalog.adapter.in.web.ApiErrorResponse;
import com.vengaveci.catalog.adapter.in.web.CatalogReferenceController.CategoryListResponse;
import com.vengaveci.catalog.adapter.in.web.CatalogReferenceController.CategoryResponse;
import com.vengaveci.catalog.adapter.in.web.CatalogReferenceController.TemplateListResponse;
import com.vengaveci.catalog.adapter.in.web.CatalogReferenceController.TemplateResponse;
import com.vengaveci.catalog.adapter.in.web.ProductController.CreateProductRequest;
import com.vengaveci.catalog.adapter.in.web.ProductController.ProductListResponse;
import com.vengaveci.catalog.adapter.in.web.ProductController.ProductPublicationResponse;
import com.vengaveci.catalog.adapter.in.web.ProductController.ProductResponse;
import com.vengaveci.catalog.adapter.in.web.ProductController.UpdateProductRequest;
import com.vengaveci.catalog.domain.ProductStatus;
import com.vengaveci.catalog.domain.UnitOfMeasure;

/** The code and contracts/openapi/visual-catalog.yaml must describe the same routes and fields. */
class CatalogApiContractTests {

	private static Map<?, ?> paths;
	private static Map<?, ?> schemas;

	@BeforeAll
	static void loadContract() throws Exception {
		Path contractPath = Path.of("..", "..", "contracts", "openapi", "visual-catalog.yaml")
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
		expected.put("/api/v1/catalog/categories", Map.of("get", Set.of("200", "401", "403")));
		expected.put("/api/v1/catalog/templates", Map.of("get", Set.of("200", "400", "401", "403")));
		expected.put("/api/v1/catalog/products", Map.of(
				"post", Set.of("201", "400", "401", "403", "409", "422"),
				"get", Set.of("200", "400", "401", "403")));
		expected.put("/api/v1/catalog/products/{productId}", Map.of(
				"get", Set.of("200", "401", "403", "404"),
				"patch", Set.of("200", "400", "401", "403", "404", "409", "422")));
		expected.put("/api/v1/catalog/products/{productId}/publication", Map.of(
				"post", Set.of("200", "401", "403", "404", "409", "422")));
		expected.put("/api/v1/catalog/products/{productId}/withdrawal", Map.of(
				"post", Set.of("200", "401", "403", "404", "409")));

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
		assertEquals(properties("CreateProductRequest"), recordComponentNames(CreateProductRequest.class));
		assertEquals(Set.of("priceCents"), Set.copyOf(list(map(schemas.get("CreateProductRequest")).get("required"))));
		assertEquals(properties("UpdateProductRequest"), recordComponentNames(UpdateProductRequest.class));
	}

	@Test
	void responseRecordsMatchTheRequiredFieldsOfTheResponseSchemas() {
		assertEquals(required("Product"), recordComponentNames(ProductResponse.class));
		assertEquals(required("ProductList"), recordComponentNames(ProductListResponse.class));
		assertEquals(required("ProductPublication"), recordComponentNames(ProductPublicationResponse.class));
		assertEquals(required("Category"), recordComponentNames(CategoryResponse.class));
		assertEquals(required("CategoryList"), recordComponentNames(CategoryListResponse.class));
		assertEquals(required("ProductTemplate"), recordComponentNames(TemplateResponse.class));
		assertEquals(required("ProductTemplateList"), recordComponentNames(TemplateListResponse.class));
		assertEquals(required("Error"), recordComponentNames(ApiErrorResponse.class));
		assertEquals(properties("Product"), required("Product"));
	}

	@Test
	void enumerationsMatchTheDomain() {
		assertEquals(enumNames(ProductStatus.class), Set.copyOf(list(map(schemas.get("ProductStatus")).get("enum"))));
		assertEquals(enumNames(UnitOfMeasure.class), Set.copyOf(list(map(schemas.get("UnitOfMeasure")).get("enum"))));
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

	private static <E extends Enum<E>> Set<String> enumNames(Class<E> type) {
		return Arrays.stream(type.getEnumConstants()).map(Enum::name).collect(Collectors.toSet());
	}

	private static Map<?, ?> map(Object value) {
		return (Map<?, ?>) value;
	}

	private static List<?> list(Object value) {
		return (List<?>) value;
	}
}
