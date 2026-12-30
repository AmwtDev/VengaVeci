package com.vengaveci.analytics.adapter.out.storage;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.vengaveci.analytics.application.port.out.RawEventArchive;
import com.vengaveci.analytics.domain.ReceivedEvent;

import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.services.s3.S3Client;

/**
 * One object per event, one JSON line each, under Hive-style partitions for Athena (01 Data Model by Service,
 * 3.10): {@code raw-events/event_date=YYYY-MM-DD/tenant_hash=H/event_type=T/{eventId}.json}. The key depends only
 * on the event, so writing it again overwrites the same object. The tenant is hashed so that bucket listings do
 * not reveal tenant ids.
 */
@Component
class S3RawEventArchive implements RawEventArchive {

	static final String PREFIX = "raw-events/";

	private final S3Client s3;
	private final String bucket;

	S3RawEventArchive(S3Client s3, @Value("${analytics.archive.bucket}") String bucket) {
		this.s3 = s3;
		this.bucket = bucket;
	}

	@Override
	public void archive(ReceivedEvent event) {
		s3.putObject(request -> request
						.bucket(bucket)
						.key(key(event))
						.contentType("application/json"),
				RequestBody.fromString(event.envelope() + "\n", StandardCharsets.UTF_8));
	}

	static String key(ReceivedEvent event) {
		return PREFIX
				+ "event_date=" + event.businessDate()
				+ "/tenant_hash=" + tenantHash(event.tenantId())
				+ "/event_type=" + event.eventType()
				+ "/" + event.eventId() + ".json";
	}

	static String tenantHash(UUID tenantId) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256")
					.digest(tenantId.toString().getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest, 0, 8);
		} catch (NoSuchAlgorithmException exception) {
			throw new IllegalStateException("SHA-256 is not available.", exception);
		}
	}
}
