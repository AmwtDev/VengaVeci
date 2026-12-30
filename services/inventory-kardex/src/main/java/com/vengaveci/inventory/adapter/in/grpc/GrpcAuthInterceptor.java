package com.vengaveci.inventory.adapter.in.grpc;

import java.util.List;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;

import com.vengaveci.inventory.adapter.in.web.CallerTenantResolver;
import com.vengaveci.inventory.adapter.in.web.KeycloakRoleAuthoritiesConverter;
import com.vengaveci.inventory.application.policy.InventoryAccessPolicy;
import com.vengaveci.inventory.domain.InventoryOperation;

import io.grpc.Context;
import io.grpc.Contexts;
import io.grpc.Metadata;
import io.grpc.ServerCall;
import io.grpc.ServerCallHandler;
import io.grpc.ServerInterceptor;
import io.grpc.Status;

/**
 * Verifies the caller's Keycloak token on every gRPC call with the same decoder as REST (issuer, audience,
 * tenant claim), then applies the READ_BALANCES rule: on-hand quantities are open to OWNER and CASHIER.
 */
class GrpcAuthInterceptor implements ServerInterceptor {

	static final Metadata.Key<String> AUTHORIZATION =
			Metadata.Key.of("authorization", Metadata.ASCII_STRING_MARSHALLER);
	private static final String BEARER = "Bearer ";
	private static final String ROLE_PREFIX = "ROLE_";

	private final JwtDecoder jwtDecoder;
	private final CallerTenantResolver tenantResolver = new CallerTenantResolver();
	private final KeycloakRoleAuthoritiesConverter roles = new KeycloakRoleAuthoritiesConverter();

	GrpcAuthInterceptor(JwtDecoder jwtDecoder) {
		this.jwtDecoder = jwtDecoder;
	}

	@Override
	public <Q, R> ServerCall.Listener<Q> interceptCall(
			ServerCall<Q, R> call, Metadata headers, ServerCallHandler<Q, R> next) {
		String authorization = headers.get(AUTHORIZATION);
		if (authorization == null || !authorization.startsWith(BEARER)) {
			return reject(call, Status.UNAUTHENTICATED.withDescription("Authentication is required."));
		}
		Jwt jwt;
		try {
			jwt = jwtDecoder.decode(authorization.substring(BEARER.length()));
		} catch (JwtException invalid) {
			return reject(call, Status.UNAUTHENTICATED.withDescription("Authentication is required."));
		}
		List<String> callerRoles = roles.convert(jwt).stream()
				.map(GrantedAuthority::getAuthority)
				.filter(authority -> authority.startsWith(ROLE_PREFIX))
				.map(authority -> authority.substring(ROLE_PREFIX.length()))
				.toList();
		UUID tenantId;
		try {
			tenantId = tenantResolver.resolve(jwt);
		} catch (AccessDeniedException denied) {
			tenantId = null;
		}
		if (tenantId == null || !InventoryAccessPolicy.permits(callerRoles, InventoryOperation.READ_BALANCES)) {
			return reject(call, Status.PERMISSION_DENIED
					.withDescription("The caller's role or tenant does not allow the operation."));
		}
		return Contexts.interceptCall(Context.current().withValue(GrpcCaller.TENANT, tenantId), call, headers, next);
	}

	private static <Q, R> ServerCall.Listener<Q> reject(ServerCall<Q, R> call, Status status) {
		call.close(status, new Metadata());
		return new ServerCall.Listener<>() {
		};
	}
}
