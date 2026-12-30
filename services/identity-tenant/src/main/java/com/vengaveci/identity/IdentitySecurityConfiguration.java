package com.vengaveci.identity;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.http.HttpStatus;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;

import com.vengaveci.identity.adapter.in.web.ApiErrorResponseWriter;
import com.vengaveci.identity.adapter.in.web.KeycloakRoleAuthoritiesConverter;
import com.vengaveci.identity.adapter.in.web.TenantAuditFilter;
import com.vengaveci.identity.adapter.in.web.TenantClaimValidator;
import com.vengaveci.identity.application.usecase.RecordRejectedTenantAttemptUseCase;

@Configuration
@EnableMethodSecurity
class IdentitySecurityConfiguration {

	@Bean
	SecurityFilterChain identitySecurityFilterChain(
			HttpSecurity http,
			JwtAuthenticationConverter jwtAuthenticationConverter,
			TenantAuditFilter tenantAuditFilter,
			ApiErrorResponseWriter errorResponseWriter) throws Exception {
		AuthenticationEntryPoint authenticationEntryPoint =
				(request, response, exception) -> errorResponseWriter.write(
						request,
						response,
						HttpStatus.UNAUTHORIZED,
						"UNAUTHORIZED",
						"Authentication is required.",
						List.of());
		AccessDeniedHandler accessDeniedHandler =
				(request, response, exception) -> errorResponseWriter.write(
						request,
						response,
						HttpStatus.FORBIDDEN,
						"FORBIDDEN",
						"The caller is not allowed to perform this operation.",
						List.of());
		return http
				.csrf(AbstractHttpConfigurer::disable)
				.sessionManagement(session ->
						session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
				.exceptionHandling(exceptionHandling -> exceptionHandling
						.authenticationEntryPoint(authenticationEntryPoint)
						.accessDeniedHandler(accessDeniedHandler))
				.authorizeHttpRequests(authorize -> authorize
						.requestMatchers("/actuator/health", "/actuator/health/**").permitAll()
						// Swagger UI and the published contract; off in an environment with SWAGGER_UI_ENABLED=false.
						.requestMatchers("/swagger-ui.html", "/swagger-ui/**", "/v3/api-docs/**", "/openapi/**").permitAll()
						.anyRequest().authenticated())
				.oauth2ResourceServer(resourceServer -> resourceServer
						.authenticationEntryPoint(authenticationEntryPoint)
						.accessDeniedHandler(accessDeniedHandler)
						.jwt(jwt -> jwt.jwtAuthenticationConverter(jwtAuthenticationConverter)))
				.addFilterBefore(tenantAuditFilter, BearerTokenAuthenticationFilter.class)
				.build();
	}

	@Bean
	TenantAuditFilter tenantAuditFilter(RecordRejectedTenantAttemptUseCase recordRejectedAttempt) {
		return new TenantAuditFilter(recordRejectedAttempt);
	}

	@Bean
	FilterRegistrationBean<TenantAuditFilter> tenantAuditFilterRegistration(TenantAuditFilter filter) {
		FilterRegistrationBean<TenantAuditFilter> registration = new FilterRegistrationBean<>(filter);
		registration.setEnabled(false);
		return registration;
	}

	@Bean
	JwtDecoder identityJwtDecoder(
			@Value("${spring.security.oauth2.resourceserver.jwt.issuer-uri}") String issuerUri,
			@Value("${spring.security.oauth2.resourceserver.jwt.jwk-set-uri}") String jwkSetUri) {
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(jwkSetUri).build();
		decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
				JwtValidators.createDefaultWithIssuer(issuerUri),
				new ApiAudienceValidator(),
				new TenantClaimValidator()));
		return decoder;
	}

	@Bean
	JwtAuthenticationConverter jwtAuthenticationConverter() {
		JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
		converter.setJwtGrantedAuthoritiesConverter(new KeycloakRoleAuthoritiesConverter());
		return converter;
	}

}
