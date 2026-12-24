package com.vengaveci.identity;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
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

import com.vengaveci.identity.adapter.in.web.ApiErrorResponseWriter;
import com.vengaveci.identity.adapter.in.web.ApiExceptionHandler;
import com.vengaveci.identity.adapter.in.web.IdentityTenantController;
import com.vengaveci.identity.adapter.in.web.TenantAccess;
import com.vengaveci.identity.application.usecase.CreateTenantUseCase;
import com.vengaveci.identity.application.usecase.RecordRejectedTenantAttemptUseCase;
import com.vengaveci.identity.domain.Tenant;

/**
 * Runs the real token decoder against a local JWKS, so that a correctly signed token can be expired without
 * waiting for Keycloak's lifetime plus the validator's 60-second clock skew.
 */
@WebMvcTest(
		value = IdentityTenantController.class,
		properties = {
				"spring.cloud.config.enabled=false",
				"spring.cloud.discovery.enabled=false",
				"eureka.client.enabled=false"
		})
@Import({
		IdentitySecurityConfiguration.class,
		TenantAccess.class,
		ApiErrorResponseWriter.class,
		ApiExceptionHandler.class
})
class ExpiredTokenTests {

	private static final String ISSUER = "http://localhost/realms/vengaveci";
	private static final RSAKey SIGNING_KEY = signingKey();
	private static final HttpServer JWKS_SERVER = jwksServer();

	@Autowired
	private MockMvc mockMvc;

	@MockitoBean
	private CreateTenantUseCase createTenant;

	@MockitoBean
	private RecordRejectedTenantAttemptUseCase recordRejectedAttempt;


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
		String body = """
				{"name":"Tienda Centro","ownerEmail":"owner@example.com"}
				""";
		when(createTenant.execute(any(), any(), any()))
				.thenReturn(new CreateTenantUseCase.Result(Tenant.create("Tienda Centro"), true));

		mockMvc.perform(post("/api/v1/tenants")
						.header("Authorization", "Bearer " + token(Instant.now().plusSeconds(300)))
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
				.andExpect(status().isCreated());
		mockMvc.perform(post("/api/v1/tenants")
						.header("Authorization", "Bearer " + token(Instant.now().minusSeconds(300)))
						.contentType(MediaType.APPLICATION_JSON)
						.content(body))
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
						.claim("realm_access", Map.of("roles", List.of("ADMIN_SAAS")))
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
