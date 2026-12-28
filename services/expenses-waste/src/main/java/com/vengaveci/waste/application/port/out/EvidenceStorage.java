package com.vengaveci.waste.application.port.out;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/** The private bucket that holds evidence photographs. The service never streams the files itself. */
public interface EvidenceStorage {

	/** A URL that lets the holder PUT exactly this object with this content type until it expires. */
	PresignedUrl presignUpload(String objectKey, String contentType, Duration ttl);

	/** A URL that lets the holder GET this object until it expires. */
	PresignedUrl presignDownload(String objectKey, Duration ttl);

	/** Empty when the object does not exist. */
	Optional<StoredObject> head(String objectKey);

	void delete(String objectKey);

	record PresignedUrl(String url, Instant expiresAt, Map<String, String> headers) {

		public PresignedUrl {
			headers = Map.copyOf(headers);
		}
	}

	record StoredObject(long sizeBytes, String contentType) {
	}
}
