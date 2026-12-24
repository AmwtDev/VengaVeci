package com.vengaveci.store;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;

import com.vengaveci.store.adapter.in.web.ApiErrorResponseWriter;
import com.vengaveci.store.adapter.in.web.ApiExceptionHandler;
import com.vengaveci.store.adapter.in.web.CallerTenantResolver;
import com.vengaveci.store.adapter.in.web.StoreAccess;
import com.vengaveci.store.adapter.in.web.StoreController;
import com.vengaveci.store.application.usecase.RecordRejectedStoreAccessUseCase;
import com.vengaveci.store.application.usecase.StoreUseCase;
import com.vengaveci.store.domain.Store;

/**
 * Runs the real token decoder against a local JWKS, so that a correctly signed token can be expired without
 * waiting for Keycloak's lifetime plus the validator's 60-second clock skew.
 */
@WebMvcTest(
		value = StoreController.class,
		properties = {
				"spring.cloud.config.enabled=false",
				"spring.cloud.discovery.enabled=false",
				"eureka.client.enabled=false"
		})
@Import({
		StoreSecurityConfiguration.class,
		ApiErrorResponseWriter.class,
		ApiExceptionHandler.class,
		CallerTenantResolver.class,
		StoreAccess.class
})
class ExpiredTokenTests {

	private static final String ISSUER = "http://localhost/realms/vengaveci";
	private static final UUID TENANT_ID = UUID.randomUUID();
	private static final RSAKey SIGNING_KEY = signingKey();
	private static final HttpServer JWKS_SERVER = jwksServer();

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private StoreUseCase storeUseCase;

	@MockitoBean
	private RecordRejectedStoreAccessUseCase recordRejectedAccess;


	@DynamicPropertySource
	static void tokenProperties(DynamicPropertyRegistry registry) {
		registry.add("spring.security.oauth2.resourceserver.jwt.issuer-uri", () -> ISSUER);
		registry.add(
				"spring.security.oauth2.resourceserver.jwt.jwk-set-uri",
				() -> "http://127.0.0.1:" + JWKS_SERVER.getAddress().getPort() + "/certs");
	}

	@AfterAll
	static void stopJwksServer() {
		JWKS_SERVER.stop(0);
	}

	@Test
	void expiredTokenIsUnauthorizedAndTheSameTokenIsAcceptedBeforeExpiry() throws Exception {
		Store store = Store.create(TENANT_ID, "Tienda Centro", "Quito", "Centro", "09:00-17:00", false);
		when(storeUseCase.get(any(), any())).thenReturn(store);

		mockMvc.perform(get("/api/v1/owner/stores/{storeId}", store.id())
						.header("Authorization", "Bearer " + token(Instant.now().plusSeconds(300))))
				.andExpect(status().isOk());
		mockMvc.perform(get("/api/v1/owner/stores/{storeId}", store.id())
						.header("Authorization", "Bearer " + token(Instant.now().minusSeconds(300))))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
	}

	private static String token(Instant expiresAt) throws JOSEException {
		SignedJWT token = new SignedJWT(
				new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(SIGNING_KEY.getKeyID()).build(),
				new JWTClaimsSet.Builder()
						.issuer(ISSUER)
						.subject("caller")
						.audience("vengaveci-api")
						.issueTime(Date.from(expiresAt.minusSeconds(300)))
						.expirationTime(Date.from(expiresAt))
						.claim("realm_access", Map.of("roles", List.of("OWNER")))
						.claim("tenant_id", TENANT_ID.toString())
						.build());
		token.sign(new RSASSASigner(SIGNING_KEY));
		return token.serialize();
	}

	private static RSAKey signingKey() {
		try {
			return new RSAKeyGenerator(2048).keyID("test-key").generate();
		} catch (JOSEException exception) {
			throw new IllegalStateException(exception);
		}
	}

	private static HttpServer jwksServer() {
		try {
			byte[] body = new JWKSet(SIGNING_KEY.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
			HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getByName("127.0.0.1"), 0), 0);
			server.createContext("/certs", exchange -> {
				exchange.getResponseHeaders().add("Content-Type", "application/json");
				exchange.sendResponseHeaders(200, body.length);
				exchange.getResponseBody().write(body);
				exchange.close();
			});
			server.start();
			return server;
		} catch (IOException exception) {
			throw new IllegalStateException(exception);
		}
	}
}
