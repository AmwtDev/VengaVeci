package com.vengaveci.identity.adapter.out.keycloak;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import java.net.URI;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import com.vengaveci.identity.application.port.out.KeycloakAdminPort.OwnerIdentity;
import com.vengaveci.identity.application.exception.OwnerProvisioningException;

class KeycloakAdminAdapterTests {

	@Test
	void createsUserWithTenantAndPasswordActionThenAssignsOwnerRole() {
		RestClient.Builder restClientBuilder = RestClient.builder();
		MockRestServiceServer server = MockRestServiceServer.bindTo(restClientBuilder).build();
		UUID tenantId = UUID.randomUUID();
		String userId = UUID.randomUUID().toString();
		String clientSecret = UUID.randomUUID().toString();
		String accessToken = UUID.randomUUID().toString();

		server.expect(requestTo("http://keycloak.test/realms/vengaveci/protocol/openid-connect/token"))
				.andExpect(method(HttpMethod.POST))
				.andExpect(content().string(org.hamcrest.Matchers.containsString("grant_type=client_credentials")))
				.andExpect(content().string(org.hamcrest.Matchers.containsString("client_secret=" + clientSecret)))
				.andRespond(withStatus(HttpStatus.OK)
						.contentType(MediaType.APPLICATION_JSON)
						.body("{\"access_token\":\"" + accessToken + "\"}"));
		server.expect(requestTo("http://keycloak.test/admin/realms/vengaveci/users"))
				.andExpect(method(HttpMethod.POST))
				.andExpect(header("Authorization", "Bearer " + accessToken))
				.andExpect(jsonPath("$.attributes.tenant_id[0]").value(tenantId.toString()))
				.andExpect(jsonPath("$.requiredActions[0]").value("UPDATE_PASSWORD"))
				.andRespond(withStatus(HttpStatus.CREATED)
						.location(URI.create("http://keycloak.test/admin/realms/vengaveci/users/" + userId)));
		server.expect(requestTo("http://keycloak.test/admin/realms/vengaveci/roles/OWNER"))
				.andExpect(method(HttpMethod.GET))
				.andExpect(header("Authorization", "Bearer " + accessToken))
				.andRespond(withStatus(HttpStatus.OK)
						.contentType(MediaType.APPLICATION_JSON)
						.body("{\"id\":\"owner-role-id\",\"name\":\"OWNER\","
								+ "\"composite\":false,\"clientRole\":false,\"containerId\":\"realm-id\"}"));
		server.expect(requestTo("http://keycloak.test/admin/realms/vengaveci/users/"
						+ userId + "/role-mappings/realm"))
				.andExpect(method(HttpMethod.POST))
				.andExpect(header("Authorization", "Bearer " + accessToken))
				.andExpect(jsonPath("$[0].id").value("owner-role-id"))
				.andRespond(withStatus(HttpStatus.NO_CONTENT));
		KeycloakAdminAdapter adapter = new KeycloakAdminAdapter(
				restClientBuilder,
				"http://keycloak.test/realms/vengaveci",
				"identity-tenant",
				clientSecret);

		assertEquals(userId, adapter.createOwner(
				new OwnerIdentity("owner@example.test", "Owner", "One"), tenantId));
		server.verify();
	}

	@Test
	void removesCreatedUserWhenKeycloakOmitsLocationHeader() {
		RestClient.Builder restClientBuilder = RestClient.builder();
		MockRestServiceServer server = MockRestServiceServer.bindTo(restClientBuilder).build();
		String userId = UUID.randomUUID().toString();
		String clientSecret = UUID.randomUUID().toString();
		String accessToken = UUID.randomUUID().toString();

		server.expect(requestTo("http://keycloak.test/realms/vengaveci/protocol/openid-connect/token"))
				.andExpect(method(HttpMethod.POST))
				.andRespond(withStatus(HttpStatus.OK)
						.contentType(MediaType.APPLICATION_JSON)
						.body("{\"access_token\":\"" + accessToken + "\"}"));
		server.expect(requestTo("http://keycloak.test/admin/realms/vengaveci/users"))
				.andExpect(method(HttpMethod.POST))
				.andRespond(withStatus(HttpStatus.CREATED));
		server.expect(requestTo("http://keycloak.test/admin/realms/vengaveci/users"
						+ "?username=owner@example.test&exact=true"))
				.andExpect(method(HttpMethod.GET))
				.andRespond(withStatus(HttpStatus.OK)
						.contentType(MediaType.APPLICATION_JSON)
						.body("[{\"id\":\"" + userId + "\",\"username\":\"owner@example.test\"}]"));
		server.expect(requestTo("http://keycloak.test/admin/realms/vengaveci/users/" + userId))
				.andExpect(method(HttpMethod.DELETE))
				.andRespond(withStatus(HttpStatus.NO_CONTENT));

		KeycloakAdminAdapter adapter = new KeycloakAdminAdapter(
				restClientBuilder,
				"http://keycloak.test/realms/vengaveci",
				"identity-tenant",
				clientSecret);

		assertThrows(OwnerProvisioningException.class, () -> adapter.createOwner(
				new OwnerIdentity("owner@example.test", "Owner", "One"), UUID.randomUUID()));
		server.verify();
	}

	@Test
	void obtainsClientCredentialsTokenForTheConfiguredClient() {
		RestClient.Builder restClientBuilder = RestClient.builder();
		MockRestServiceServer server = MockRestServiceServer.bindTo(restClientBuilder).build();
		String clientId = "identity-tenant";
		String clientSecret = UUID.randomUUID().toString();
		String accessToken = UUID.randomUUID().toString();

		server.expect(requestTo("http://keycloak.test/realms/vengaveci/protocol/openid-connect/token"))
				.andExpect(method(HttpMethod.POST))
				.andExpect(content().string(org.hamcrest.Matchers.containsString("client_id=" + clientId)))
				.andExpect(content().string(org.hamcrest.Matchers.containsString("client_secret=" + clientSecret)))
				.andRespond(withStatus(HttpStatus.OK)
						.contentType(MediaType.APPLICATION_JSON)
						.body("{\"access_token\":\"" + accessToken + "\"}"));

		KeycloakAdminAdapter adapter = new KeycloakAdminAdapter(
				restClientBuilder,
				"http://keycloak.test/realms/vengaveci",
				clientId,
				clientSecret);

		assertEquals(accessToken, adapter.getAccessToken());
		server.verify();
	}
}
