package com.vengaveci.waste;

import java.time.Clock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration
class WasteConfiguration {

	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}
}
