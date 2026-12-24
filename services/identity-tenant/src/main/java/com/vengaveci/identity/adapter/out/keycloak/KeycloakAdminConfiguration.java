package com.vengaveci.identity.adapter.out.keycloak;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Configuration(proxyBeanMethods = false)
class KeycloakAdminConfiguration {

	@Bean
	RestClient.Builder keycloakRestClientBuilder() {
		return RestClient.builder();
	}
}
