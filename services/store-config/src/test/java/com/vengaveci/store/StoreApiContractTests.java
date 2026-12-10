package com.vengaveci.store;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import com.vengaveci.store.adapter.in.web.ApiErrorResponse;
import com.vengaveci.store.adapter.in.web.StoreController.CreateStoreRequest;
import com.vengaveci.store.adapter.in.web.StoreController.StoreActivationResponse;
import com.vengaveci.store.adapter.in.web.StoreController.StoreResponse;
import com.vengaveci.store.adapter.in.web.StoreController.UpdateStoreRequest;

class StoreApiContractTests {

	@Test
	void routesAndResponseModelsMatchTheOpenApiContract() throws Exception {
		Path contractPath = Path.of("..", "..", "contracts", "openapi", "store-config.yaml")
				.toAbsolutePath()
				.normalize();
		try (InputStream input = Files.newInputStream(contractPath)) {
			Map<?, ?> contract = new Yaml().load(input);
			Map<?, ?> paths = map(contract.get("paths"));
			Map<?, ?> components = map(contract.get("components"));
			Map<?, ?> schemas = map(components.get("schemas"));

			Map<?, ?> createPath = map(paths.get("/api/v1/owner/stores"));
			Map<?, ?> itemPath = map(paths.get("/api/v1/owner/stores/{storeId}"));
			Map<?, ?> activationPath = map(paths.get("/api/v1/owner/stores/{storeId}/activation"));
			assertEquals(Set.of("post"), createPath.keySet());
			assertEquals(Set.of("get", "patch"), itemPath.keySet());
			assertEquals(Set.of("post"), activationPath.keySet());
			assertEquals(
					Set.of("commercialName", "city", "neighborhood", "openingHours", "pickupEnabled"),
					recordComponentNames(CreateStoreRequest.class));
			assertEquals(
					Set.of("commercialName", "city", "neighborhood", "openingHours", "pickupEnabled"),
					recordComponentNames(UpdateStoreRequest.class));
			assertEquals(
					Set.copyOf((java.util.List<?>) map(schemas.get("Store")).get("required")),
					recordComponentNames(StoreResponse.class));
			assertEquals(
					Set.copyOf((java.util.List<?>) map(schemas.get("StoreActivation")).get("required")),
					recordComponentNames(StoreActivationResponse.class));
			assertEquals(
					Set.copyOf((java.util.List<?>) map(schemas.get("Error")).get("required")),
					recordComponentNames(ApiErrorResponse.class));
			assertEquals(
					Set.of("201", "400", "401", "403"),
					map(map(createPath.get("post")).get("responses")).keySet());
			assertEquals(
					"#/components/schemas/Store",
					schemaRef(map(map(map(map(map(map(createPath.get("post")).get("responses"))
							.get("201")).get("content")).get("application/json")).get("schema"))));
			assertEquals(
					Set.of("200", "401", "403", "404"),
					map(map(itemPath.get("get")).get("responses")).keySet());
			assertEquals(
					Set.of("200", "400", "401", "403", "404", "409"),
					map(map(itemPath.get("patch")).get("responses")).keySet());
			assertEquals(
					Set.of("200", "401", "403", "404", "409", "422"),
					map(map(activationPath.get("post")).get("responses")).keySet());
			assertEquals(
					"#/components/schemas/StoreActivation",
					schemaRef(map(map(map(map(map(map(activationPath.get("post")).get("responses"))
							.get("200")).get("content")).get("application/json")).get("schema"))));
		}
	}

	private static String schemaRef(Map<?, ?> schema) {
		return (String) schema.get("$ref");
	}

	private static Map<?, ?> map(Object value) {
		return (Map<?, ?>) value;
	}

	private static Set<String> recordComponentNames(Class<?> recordType) {
		return Arrays.stream(recordType.getRecordComponents())
				.map(java.lang.reflect.RecordComponent::getName)
				.collect(Collectors.toSet());
	}
}
