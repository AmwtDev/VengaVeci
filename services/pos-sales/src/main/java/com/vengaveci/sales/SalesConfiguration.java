package com.vengaveci.sales;

import java.net.URI;
import java.time.Clock;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.dynamodb.DynamoDbClient;
import software.amazon.awssdk.services.dynamodb.DynamoDbClientBuilder;

@Configuration
class SalesConfiguration {

	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}

	/**
	 * In AWS the client uses the pod's IAM role. With an endpoint override (DynamoDB Local in Compose and tests),
	 * it uses placeholder credentials, which DynamoDB Local accepts.
	 */
	@Bean(destroyMethod = "close")
	DynamoDbClient dynamoDbClient(
			@Value("${sales.dynamodb.region}") String region,
			@Value("${sales.dynamodb.endpoint:}") String endpoint) {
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
