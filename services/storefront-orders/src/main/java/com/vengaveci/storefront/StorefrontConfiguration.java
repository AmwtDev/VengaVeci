package com.vengaveci.storefront;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class StorefrontConfiguration {

	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}
}
