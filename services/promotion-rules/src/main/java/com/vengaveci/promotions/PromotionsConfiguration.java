package com.vengaveci.promotions;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import com.vengaveci.promotions.application.port.out.PromotionsRepository;
import com.vengaveci.promotions.application.usecase.PromotionDecisionUseCase;
import com.vengaveci.promotions.application.usecase.PromotionQueryUseCase;
import com.vengaveci.promotions.application.usecase.ProposeRescueUseCase;
import com.vengaveci.promotions.domain.RescuePricing;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClientBuilder;

@Configuration
class PromotionsConfiguration {

	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}

	/** BR-02's minimum margin as a share of cost; 10% until the product owner sets the real figure. */
	@Bean
	RescuePricing rescuePricing(@Value("${promotions.pricing.minimum-margin-rate:0.10}") BigDecimal marginRate) {
		return new RescuePricing(marginRate);
	}

	@Bean
	ProposeRescueUseCase proposeRescueUseCase(PromotionsRepository repository, RescuePricing pricing, Clock clock) {
		return new ProposeRescueUseCase(repository, pricing, clock);
	}

	@Bean
	PromotionDecisionUseCase promotionDecisionUseCase(PromotionsRepository repository, Clock clock) {
		return new PromotionDecisionUseCase(repository, clock);
	}

	@Bean
	PromotionQueryUseCase promotionQueryUseCase(PromotionsRepository repository, Clock clock) {
		return new PromotionQueryUseCase(repository, clock);
	}

	/**
	 * In AWS the client uses the pod's IAM role. With an endpoint override (DynamoDB Local in Compose and tests),
	 * it uses placeholder credentials, which DynamoDB Local accepts.
	 */
	@Bean(destroyMethod = "close")
	DynamoDbClient dynamoDbClient(
			@Value("${promotions.dynamodb.region}") String region,
			@Value("${promotions.dynamodb.endpoint:}") String endpoint) {
		DynamoDbClientBuilder builder = DynamoDbClient.builder()
				.region(Region.of(region))
				.httpClientBuilder(UrlConnectionHttpClient.builder());
		if (endpoint.isBlank()) {
			builder.credentialsProvider(DefaultCredentialsProvider.builder().build());
		} else {
			builder.endpointOverride(URI.create(endpoint))
					.credentialsProvider(StaticCredentialsProvider.create(AwsBasicCredentials.create("local", "local")));
		}
		return builder.build();
	}
}
