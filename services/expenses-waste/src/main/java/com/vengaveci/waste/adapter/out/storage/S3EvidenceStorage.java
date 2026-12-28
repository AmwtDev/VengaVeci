package com.vengaveci.waste.adapter.out.storage;

import java.time.Duration;
import java.util.Map;
import java.util.Optional;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.vengaveci.waste.application.port.out.EvidenceStorage;

import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;
import software.amazon.awssdk.services.s3.model.GetObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectRequest;
import software.amazon.awssdk.services.s3.model.HeadObjectResponse;
import software.amazon.awssdk.services.s3.model.NoSuchKeyException;
import software.amazon.awssdk.services.s3.model.PutObjectRequest;
import software.amazon.awssdk.services.s3.model.S3Exception;
import software.amazon.awssdk.services.s3.presigner.S3Presigner;
import software.amazon.awssdk.services.s3.presigner.model.PresignedGetObjectRequest;
import software.amazon.awssdk.services.s3.presigner.model.PresignedPutObjectRequest;

@Component
class S3EvidenceStorage implements EvidenceStorage {

	private final S3Client s3;
	private final S3Presigner presigner;
	private final String bucket;

	S3EvidenceStorage(S3Client s3, S3Presigner presigner, @Value("${waste.evidence.bucket}") String bucket) {
		this.s3 = s3;
		this.presigner = presigner;
		this.bucket = bucket;
	}

	@Override
	public PresignedUrl presignUpload(String objectKey, String contentType, Duration ttl) {
		// The content type is part of the signature: S3 rejects an upload with any other type.
		PresignedPutObjectRequest presigned = presigner.presignPutObject(request -> request
				.signatureDuration(ttl)
				.putObjectRequest(PutObjectRequest.builder()
						.bucket(bucket)
						.key(objectKey)
						.contentType(contentType)
						.build()));
		return new PresignedUrl(presigned.url().toString(), presigned.expiration(),
				Map.of("Content-Type", contentType));
	}

	@Override
	public PresignedUrl presignDownload(String objectKey, Duration ttl) {
		PresignedGetObjectRequest presigned = presigner.presignGetObject(request -> request
				.signatureDuration(ttl)
				.getObjectRequest(GetObjectRequest.builder().bucket(bucket).key(objectKey).build()));
		return new PresignedUrl(presigned.url().toString(), presigned.expiration(), Map.of());
	}

	@Override
	public Optional<StoredObject> head(String objectKey) {
		try {
			HeadObjectResponse head = s3.headObject(HeadObjectRequest.builder().bucket(bucket).key(objectKey).build());
			return Optional.of(new StoredObject(head.contentLength() == null ? 0 : head.contentLength(),
					head.contentType()));
		} catch (NoSuchKeyException exception) {
			return Optional.empty();
		} catch (S3Exception exception) {
			if (exception.statusCode() == 404) {
				return Optional.empty();
			}
			throw exception;
		}
	}

	@Override
	public void delete(String objectKey) {
		s3.deleteObject(DeleteObjectRequest.builder().bucket(bucket).key(objectKey).build());
	}
}
