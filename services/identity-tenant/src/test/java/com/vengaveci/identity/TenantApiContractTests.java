package com.vengaveci.identity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.util.Set;

import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;

import com.vengaveci.identity.adapter.in.web.ApiErrorResponse;
import com.vengaveci.identity.adapter.in.web.IdentityTenantController.CreateTenantRequest;
import com.vengaveci.identity.adapter.in.web.IdentityTenantController.TenantResponse;

class TenantApiContractTests {

	@Test
	void requestAndResponseModelsMatchTheOpenApiContract() throws Exception {
		Path contractPath = Path.of("..", "..", "contracts", "openapi", "identity-tenant.yaml")
				.toAbsolutePath()
				.normalize();
		try (InputStream input = Files.newInputStream(contractPath)) {
			Map<?, ?> contract = new Yaml().load(input);
			Map<?, ?> paths = map(contract.get("paths"));
			Map<?, ?> tenantPath = map(paths.get("/api/v1/tenants"));
			Map<?, ?> operation = map(tenantPath.get("post"));
			Map<?, ?> responses = map(operation.get("responses"));
			assertTrue(responses.keySet().containsAll(Set.of("201", "400", "401", "403", "409")));

			Map<?, ?> components = map(contract.get("components"));
			Map<?, ?> schemas = map(components.get("schemas"));
			Map<?, ?> createRequest = map(schemas.get("CreateTenantRequest"));
			Map<?, ?> tenant = map(schemas.get("Tenant"));
			Map<?, ?> error = map(schemas.get("Error"));

			assertEquals(Set.of("name", "ownerEmail"), Set.copyOf((java.util.List<?>) createRequest.get("required")));
			assertEquals(Set.of("tenantId", "name", "status"), Set.copyOf((java.util.List<?>) tenant.get("required")));
			assertEquals(
					Set.of("code", "message", "details", "correlationId", "timestamp"),
					Set.copyOf((java.util.List<?>) error.get("required")));
			assertEquals(
					Set.of("name", "ownerEmail"),
					recordComponentNames(CreateTenantRequest.class));
			assertEquals(Set.of("tenantId", "name", "status"), recordComponentNames(TenantResponse.class));
			assertEquals(
					Set.of("code", "message", "details", "correlationId", "timestamp"),
					recordComponentNames(ApiErrorResponse.class));
		}
	}

	private static Map<?, ?> map(Object value) {
		return (Map<?, ?>) value;
	}

	private static Set<String> recordComponentNames(Class<?> recordType) {
		return java.util.Arrays.stream(recordType.getRecordComponents())
				.map(java.lang.reflect.RecordComponent::getName)
				.collect(java.util.stream.Collectors.toSet());
	}
}
