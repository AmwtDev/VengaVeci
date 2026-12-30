package com.vengaveci.storefront;

import java.util.List;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.web.authentication.BearerTokenAuthenticationFilter;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.AccessDeniedHandler;

import com.vengaveci.storefront.adapter.in.web.ApiErrorResponseWriter;
import com.vengaveci.storefront.adapter.in.web.CorrelationIdFilter;
import com.vengaveci.storefront.adapter.in.web.KeycloakRoleAuthoritiesConverter;

@Configuration
@EnableMethodSecurity
class StorefrontSecurityConfiguration {

	@Bean
	SecurityFilterChain storefrontSecurityFilterChain(
			HttpSecurity http,
			JwtAuthenticationConverter storefrontJwtAuthenticationConverter,
			CorrelationIdFilter correlationIdFilter,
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
						"The caller's role or tenant does not allow the operation.",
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
						// The portal's promotion search is public (API spec 3.3).
						.requestMatchers(HttpMethod.GET, "/api/v1/stores/*/promotions").permitAll()
						.anyRequest().authenticated())
				.oauth2ResourceServer(resourceServer -> resourceServer
						.authenticationEntryPoint(authenticationEntryPoint)
						.accessDeniedHandler(accessDeniedHandler)
						.jwt(jwt -> jwt.jwtAuthenticationConverter(storefrontJwtAuthenticationConverter)))
				.addFilterBefore(correlationIdFilter, BearerTokenAuthenticationFilter.class)
				.build();
	}

	@Bean
	CorrelationIdFilter correlationIdFilter() {
		return new CorrelationIdFilter();
	}

	@Bean
	FilterRegistrationBean<CorrelationIdFilter> correlationIdFilterRegistration(CorrelationIdFilter filter) {
		FilterRegistrationBean<CorrelationIdFilter> registration = new FilterRegistrationBean<>(filter);
		registration.setEnabled(false);
		return registration;
	}

	@Bean
	JwtDecoder storefrontJwtDecoder(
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
	JwtAuthenticationConverter storefrontJwtAuthenticationConverter() {
		JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
		converter.setJwtGrantedAuthoritiesConverter(new KeycloakRoleAuthoritiesConverter());
		return converter;
	}
}
