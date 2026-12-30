package com.vengaveci.analytics.application.usecase;

import java.time.Clock;

import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import com.vengaveci.analytics.application.port.out.AuditTrail;
import com.vengaveci.analytics.application.port.out.RawEventArchive;
import com.vengaveci.analytics.domain.ReceivedEvent;

/**
 * Archives the raw event, then appends it to the audit trail and recalculates its day in one transaction. The
 * archive write comes first and is idempotent, so a failure after it is retried without losing or doubling data;
 * a redelivered event is archived again under the same key and changes nothing else.
 */
@Service
public class IngestEventUseCase {

	private final AuditTrail trail;
	private final RawEventArchive archive;
	private final TransactionTemplate transaction;
	private final Clock clock;

	public IngestEventUseCase(AuditTrail trail, RawEventArchive archive, TransactionTemplate transaction,
			Clock clock) {
		this.trail = trail;
		this.archive = archive;
		this.transaction = transaction;
		this.clock = clock;
	}

	/** Returns false when the event was already in the trail. */
	public boolean ingest(ReceivedEvent event) {
		archive.archive(event);
		Boolean appended = transaction.execute(status -> {
			if (!trail.append(event, clock.instant())) {
				return false;
			}
			trail.recalculateDay(event.tenantId(), event.businessDate(), clock.instant());
			return true;
		});
		return Boolean.TRUE.equals(appended);
	}
}
