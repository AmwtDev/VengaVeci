package com.vengaveci.storefront;

import org.flywaydb.core.Flyway;
import org.springframework.boot.flyway.autoconfigure.FlywayMigrationStrategy;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * In Production the release pipeline migrates the schema before the new version starts. The service only
 * checks that the schema matches its code, and refuses to start when it is ahead, behind, or altered.
 */
@Configuration
@Profile("production")
class ProductionMigrationConfiguration {

	@Bean
	FlywayMigrationStrategy validateOnlyMigrationStrategy() {
		return Flyway::validate;
	}
}
