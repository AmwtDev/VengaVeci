package com.vengaveci.waste.adapter.out.storage;

import java.net.URI;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import software.amazon.awssdk.auth.credentials.AwsCredentialsProvider;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.DefaultCredentialsProvider;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.http.urlconnection.UrlConnectionHttpClient;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.S3ClientBuilder;
import software.amazon.awssdk.services.s3.S3Configuration;
import software.amazon.awssdk.services.s3.model.BucketAlreadyOwnedByYouException;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;

/**
 * In AWS the clients use the pod's IAM role. With an endpoint override (S3Mock in Compose and tests) they use
 * placeholder credentials and path-style URLs. Presigned URLs use the public endpoint, which a browser can reach;
 * the service itself talks to the internal one.
 */
@Configuration
class EvidenceStorageConfiguration {

	private static final Logger LOG = LoggerFactory.getLogger(EvidenceStorageConfiguration.class);

	@Bean(destroyMethod = "close")
	S3Client s3Client(
			@Value("${waste.evidence.region}") String region,
			@Value("${waste.evidence.endpoint:}") String endpoint) {
		S3ClientBuilder builder = S3Client.builder()
				.region(Region.of(region))
				.httpClientBuilder(UrlConnectionHttpClient.builder())
				.credentialsProvider(credentials(endpoint));
		if (!endpoint.isBlank()) {
			builder.endpointOverride(URI.create(endpoint)).forcePathStyle(true);
		}
		return builder.build();
	}

	@Bean(destroyMethod = "close")
	S3Presigner s3Presigner(
			@Value("${waste.evidence.region}") String region,
			@Value("${waste.evidence.endpoint:}") String endpoint,
			@Value("${waste.evidence.public-endpoint:}") String publicEndpoint) {
		String presignEndpoint = publicEndpoint.isBlank() ? endpoint : publicEndpoint;
		S3Presigner.Builder builder = S3Presigner.builder()
				.region(Region.of(region))
				.credentialsProvider(credentials(endpoint));
		if (!presignEndpoint.isBlank()) {
			builder.endpointOverride(URI.create(presignEndpoint))
					.serviceConfiguration(S3Configuration.builder().pathStyleAccessEnabled(true).build());
		}
		return builder.build();
	}

	/** Creates the bucket at startup; only for S3Mock in Compose and tests. Terraform owns it in AWS. */
	@Bean
	@ConditionalOnProperty(name = "waste.evidence.create-bucket", havingValue = "true")
	ApplicationRunner createEvidenceBucket(S3Client s3, @Value("${waste.evidence.bucket}") String bucket) {
		return arguments -> {
			try {
				s3.createBucket(request -> request.bucket(bucket));
				LOG.info("Created the evidence bucket {}.", bucket);
			} catch (BucketAlreadyOwnedByYouException exception) {
				LOG.info("The evidence bucket {} already exists.", bucket);
			}
		};
	}

	private static AwsCredentialsProvider credentials(String endpoint) {
		return endpoint.isBlank()
				? DefaultCredentialsProvider.builder().build()
				: StaticCredentialsProvider.create(AwsBasicCredentials.create("local", "local"));
	}
}
