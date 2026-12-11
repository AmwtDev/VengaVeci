package com.vengaveci.identity.adapter.out.keycloak;

import java.net.URI;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.util.UriComponentsBuilder;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.vengaveci.identity.application.exception.OwnerProvisioningException;
import com.vengaveci.identity.application.port.out.KeycloakAdminPort;
import com.vengaveci.identity.application.port.out.KeycloakAdminPort.OwnerIdentity;

@Component
public class KeycloakAdminAdapter implements KeycloakAdminPort {

	private static final String OWNER_ROLE = "OWNER";

	private final RestClient restClient;
	private final URI tokenEndpoint;
	private final URI adminRealmEndpoint;
	private final String clientId;
	private final String clientSecret;

	public KeycloakAdminAdapter(
			RestClient.Builder restClientBuilder,
			String issuerUri,
			String clientId,
			String clientSecret) {
		this(restClientBuilder, issuerUri, clientId, clientSecret, "");
	}

	@Autowired
	public KeycloakAdminAdapter(
			RestClient.Builder restClientBuilder,
			@Value("${KEYCLOAK_ISSUER_URI}") String issuerUri,
			@Value("${KEYCLOAK_ADMIN_CLIENT_ID}") String clientId,
			@Value("${KEYCLOAK_ADMIN_CLIENT_SECRET}") String clientSecret,
			@Value("${KEYCLOAK_SERVER_BASE_URI:}") String serverBaseUri) {
		this.restClient = restClientBuilder.build();
		URI issuer = URI.create(issuerUri.replaceAll("/+$", ""));
		if (issuer.getRawPath() == null || !issuer.getRawPath().matches(".*/realms/[^/]+")) {
			throw new IllegalArgumentException("KEYCLOAK_ISSUER_URI must identify a Keycloak realm.");
		}
		String internalOrigin = StringUtils.hasText(serverBaseUri)
				? serverBaseUri.replaceAll("/+$", "")
				: issuer.getScheme() + "://" + issuer.getRawAuthority();
		String realmPath = issuer.getRawPath();
		this.tokenEndpoint = URI.create(internalOrigin + realmPath + "/protocol/openid-connect/token");
		this.adminRealmEndpoint = URI.create(internalOrigin + "/admin" + realmPath);
		this.clientId = clientId;
		this.clientSecret = clientSecret;
	}

	@Override
	public String createOwner(OwnerIdentity owner, UUID tenantId) {
		String accessToken = getAccessToken();
		URI userUri = adminRealmEndpoint.resolve(adminRealmEndpoint.getPath() + "/users");
		UserRepresentation newUser = new UserRepresentation(
				owner.email(),
				owner.email(),
				owner.firstName(),
				owner.lastName(),
				true,
				false,
				Map.of("tenant_id", List.of(tenantId.toString())),
				List.of("UPDATE_PASSWORD"));

		URI userLocation;
		try {
			userLocation = restClient.post()
					.uri(userUri)
					.headers(headers -> headers.setBearerAuth(accessToken))
					.contentType(MediaType.APPLICATION_JSON)
					.body(newUser)
					.retrieve()
					.toBodilessEntity()
					.getHeaders()
					.getLocation();
		} catch (RestClientException exception) {
			throw new OwnerProvisioningException(exception);
		}

		String userId;
		try {
			userId = lastPathSegment(userLocation);
		} catch (OwnerProvisioningException exception) {
			try {
				deleteUser(accessToken, findUserIdByUsername(accessToken, owner.email()));
			} catch (RuntimeException cleanupFailure) {
				exception.addSuppressed(cleanupFailure);
			}
			throw exception;
		}
		try {
			KeycloakRealmRole ownerRole = restClient.get()
					.uri(adminRealmEndpoint + "/roles/" + OWNER_ROLE)
					.headers(headers -> headers.setBearerAuth(accessToken))
					.retrieve()
					.body(KeycloakRealmRole.class);
			if (ownerRole == null || ownerRole.id() == null || ownerRole.id().isBlank()) {
				throw new OwnerProvisioningException();
			}
			restClient.post()
					.uri(URI.create(adminRealmEndpoint + "/users/" + userId + "/role-mappings/realm"))
					.headers(headers -> headers.setBearerAuth(accessToken))
					.contentType(MediaType.APPLICATION_JSON)
					.body(List.of(ownerRole))
					.retrieve()
					.toBodilessEntity();
			return userId;
		} catch (RuntimeException exception) {
			try {
				deleteUser(accessToken, userId);
			} catch (RuntimeException cleanupFailure) {
				exception.addSuppressed(cleanupFailure);
			}
			if (exception instanceof OwnerProvisioningException provisioningException) {
				throw provisioningException;
			}
			throw new OwnerProvisioningException(exception);
		}
	}

	@Override
	public void deleteUser(String userId) {
		deleteUser(getAccessToken(), userId);
	}

	public String getAccessToken() {
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("grant_type", "client_credentials");
		form.add("client_id", clientId);
		form.add("client_secret", clientSecret);
		try {
			TokenResponse response = restClient.post()
					.uri(tokenEndpoint)
					.contentType(MediaType.APPLICATION_FORM_URLENCODED)
					.body(form)
					.retrieve()
					.body(TokenResponse.class);
			if (response == null || response.accessToken() == null || response.accessToken().isBlank()) {
				throw new OwnerProvisioningException();
			}
			return response.accessToken();
		} catch (RestClientException exception) {
			throw new OwnerProvisioningException(exception);
		}
	}

	private void deleteUser(String accessToken, String userId) {
		restClient.delete()
				.uri(URI.create(adminRealmEndpoint + "/users/" + userId))
				.headers(headers -> headers.setBearerAuth(accessToken))
				.retrieve()
				.toBodilessEntity();
	}

	private String findUserIdByUsername(String accessToken, String username) {
		URI searchUri = UriComponentsBuilder.fromUri(adminRealmEndpoint)
				.path("/users")
				.queryParam("username", username)
				.queryParam("exact", true)
				.build()
				.encode()
				.toUri();
		List<KeycloakUserSummary> matches = restClient.get()
				.uri(searchUri)
				.headers(headers -> headers.setBearerAuth(accessToken))
				.retrieve()
				.body(new ParameterizedTypeReference<>() {
				});
		if (matches == null || matches.size() != 1
				|| !username.equals(matches.get(0).username())
				|| matches.get(0).id() == null || matches.get(0).id().isBlank()) {
			throw new OwnerProvisioningException();
		}
		return matches.get(0).id();
	}

	private String lastPathSegment(URI location) {
		if (location == null || location.getPath() == null) {
			throw new OwnerProvisioningException();
		}
		String path = location.getPath();
		String usersPath = adminRealmEndpoint.getPath() + "/users/";
		if (!path.startsWith(usersPath)) {
			throw new OwnerProvisioningException();
		}
		String userId = path.substring(usersPath.length());
		if (userId.isBlank() || userId.contains("/")) {
			throw new OwnerProvisioningException();
		}
		return userId;
	}

	private record UserRepresentation(
			String username,
			String email,
			String firstName,
			String lastName,
			boolean enabled,
			boolean emailVerified,
			Map<String, List<String>> attributes,
			List<String> requiredActions) {
	}

	@JsonIgnoreProperties(ignoreUnknown = true)
	private record KeycloakRealmRole(
			String id,
			String name) {
	}

	private record TokenResponse(@JsonProperty("access_token") String accessToken) {
	}

	private record KeycloakUserSummary(String id, String username) {
	}
}
