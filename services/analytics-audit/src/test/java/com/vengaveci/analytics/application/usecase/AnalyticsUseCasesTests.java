package com.vengaveci.analytics.application.usecase;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionTemplate;

import com.vengaveci.analytics.application.exception.InvalidRequestException;
import com.vengaveci.analytics.application.port.out.AuditTrail;
import com.vengaveci.analytics.application.port.out.RawEventArchive;
import com.vengaveci.analytics.application.usecase.AnalyticsQueryUseCase.DailyReport;
import com.vengaveci.analytics.domain.AuditEntry;
import com.vengaveci.analytics.domain.DailyMetrics;
import com.vengaveci.analytics.domain.Page;
import com.vengaveci.analytics.domain.ReceivedEvent;

class AnalyticsUseCasesTests {

	private static final UUID TENANT = UUID.randomUUID();
	private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-29T17:00:00Z"), ZoneOffset.UTC);

	/** Runs the callback inline, as a transaction would. */
	private static final TransactionTemplate INLINE = new TransactionTemplate() {
		@Override
		public <T> T execute(TransactionCallback<T> action) {
			return action.doInTransaction(new SimpleTransactionStatus());
		}
	};

	private static final class FakeTrail implements AuditTrail {
		final Map<UUID, ReceivedEvent> events = new HashMap<>();
		final List<LocalDate> recalculated = new ArrayList<>();
		final Map<LocalDate, DailyMetrics> metrics = new HashMap<>();

		@Override
		public boolean append(ReceivedEvent event, Instant receivedAt) {
			return events.putIfAbsent(event.eventId(), event) == null;
		}

		@Override
		public void recalculateDay(UUID tenantId, LocalDate day, Instant now) {
			recalculated.add(day);
		}

		@Override
		public int rebuild(UUID tenantId, Instant now) {
			return metrics.size();
		}

		@Override
		public List<DailyMetrics> daily(UUID tenantId, LocalDate from, LocalDate to) {
			return metrics.values().stream().filter(day -> !day.date().isBefore(from) && !day.date().isAfter(to))
					.toList();
		}

		@Override
		public Page<AuditEntry> entries(UUID tenantId, String eventType, Long cursor, int limit) {
			return new Page<>(List.of(), null);
		}
	}

	private static ReceivedEvent event(UUID id) {
		return new ReceivedEvent(id, TENANT, "SaleRecorded.v1", 1, "Sale", "s-1", "pos-sales", "c",
				Instant.parse("2026-12-29T15:00:00Z"), "{}");
	}

	@Test
	void anEventIsArchivedEveryTimeButCountedOnce() {
		FakeTrail trail = new FakeTrail();
		List<UUID> archived = new ArrayList<>();
		RawEventArchive archive = event -> archived.add(event.eventId());
		IngestEventUseCase ingest = new IngestEventUseCase(trail, archive, INLINE, CLOCK);
		UUID id = UUID.randomUUID();

		assertTrue(ingest.ingest(event(id)));
		assertFalse(ingest.ingest(event(id)));

		assertEquals(List.of(id, id), archived, "The archive key is the event, so a second write is harmless.");
		assertEquals(List.of(LocalDate.parse("2026-12-29")), trail.recalculated);
	}

	@Test
	void aFailedArchiveStoresNothingSoTheEventIsRetried() {
		FakeTrail trail = new FakeTrail();
		IngestEventUseCase ingest = new IngestEventUseCase(trail, event -> {
			throw new IllegalStateException("S3 is down");
		}, INLINE, CLOCK);

		assertThrows(IllegalStateException.class, () -> ingest.ingest(event(UUID.randomUUID())));
		assertTrue(trail.events.isEmpty());
	}

	@Test
	void dailyReportFillsEmptyDaysAndAddsTheTotals() {
		FakeTrail trail = new FakeTrail();
		LocalDate first = LocalDate.parse("2026-12-27");
		trail.metrics.put(first, new DailyMetrics(first, 2, 500, 1, 3, 1, 1, 765, 0, 2));
		trail.metrics.put(first.plusDays(2), new DailyMetrics(first.plusDays(2), 1, 250, 0, 0, 2, 0, 0, 1, 0));
		AnalyticsQueryUseCase query = new AnalyticsQueryUseCase(trail, CLOCK);

		DailyReport report = query.daily(TENANT, first, first.plusDays(2));

		assertEquals(List.of(first, first.plusDays(1), first.plusDays(2)),
				report.days().stream().map(DailyMetrics::date).toList());
		assertEquals(DailyMetrics.empty(first.plusDays(1)), report.days().get(1));
		assertEquals(new DailyMetrics(null, 3, 750, 1, 3, 3, 1, 765, 1, 2), report.totals());
	}

	@Test
	void dailyReportRejectsReversedAndLongRanges() {
		AnalyticsQueryUseCase query = new AnalyticsQueryUseCase(new FakeTrail(), CLOCK);
		LocalDate day = LocalDate.parse("2026-12-29");

		assertEquals(List.of("to"), assertThrows(InvalidRequestException.class,
				() -> query.daily(TENANT, day, day.minusDays(1))).fields());
		assertThrows(InvalidRequestException.class, () -> query.daily(TENANT, day, day.plusDays(92)));
		assertEquals(92, query.daily(TENANT, day, day.plusDays(91)).days().size());
	}
}
