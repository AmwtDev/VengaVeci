package com.vengaveci.analytics.adapter.out.storage;

import java.net.URI;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException;

/**
 * In AWS the client uses the pod's IAM role. With an endpoint override (S3Mock in Compose and tests) it uses
 * placeholder credentials and path-style URLs.
 */
@Configuration
class ArchiveStorageConfiguration {

	private static final Logger LOG = LoggerFactory.getLogger(ArchiveStorageConfiguration.class);

	@Bean(destroyMethod = "close")
	S3Client s3Client(
			@Value("${analytics.archive.region}") String region,
			@Value("${analytics.archive.endpoint:}") String endpoint) {
		S3ClientBuilder builder = S3Client.builder()
				.region(Region.of(region))
				.httpClientBuilder(UrlConnectionHttpClient.builder())
				.credentialsProvider(credentials(endpoint));
		if (!endpoint.isBlank()) {
			builder.endpointOverride(URI.create(endpoint)).forcePathStyle(true);
		}
		return builder.build();
	}

	/** Creates the bucket at startup; only for S3Mock in Compose and tests. Terraform owns it in AWS (AM-84). */
	@Bean
	@ConditionalOnProperty(name = "analytics.archive.create-bucket", havingValue = "true")
	ApplicationRunner createRawEventsBucket(S3Client s3, @Value("${analytics.archive.bucket}") String bucket) {
		return arguments -> {
			try {
				s3.createBucket(request -> request.bucket(bucket));
				LOG.info("Created the raw events bucket {}.", bucket);
			} catch (BucketAlreadyOwnedByYouException exception) {
				LOG.info("The raw events bucket {} already exists.", bucket);
			}
		};
	}

	private static AwsCredentialsProvider credentials(String endpoint) {
		return endpoint.isBlank()
				? DefaultCredentialsProvider.builder().build()
				: StaticCredentialsProvider.create(AwsBasicCredentials.create("local", "local"));
	}
}
