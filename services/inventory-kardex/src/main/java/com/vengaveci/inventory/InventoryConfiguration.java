package com.vengaveci.inventory;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class InventoryConfiguration {

	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}
}
