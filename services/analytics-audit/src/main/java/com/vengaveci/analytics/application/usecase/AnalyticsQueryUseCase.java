package com.vengaveci.analytics.application.usecase;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.vengaveci.analytics.application.exception.InvalidRequestException;
import com.vengaveci.analytics.application.port.out.AuditTrail;
import com.vengaveci.analytics.domain.AuditEntry;
import com.vengaveci.analytics.domain.DailyMetrics;
import com.vengaveci.analytics.domain.Page;

/** The owner's indicators and audit trail, always for the caller's own tenant. */
@Service
public class AnalyticsQueryUseCase {

	public static final int MAX_DAYS = 92;

	private final AuditTrail trail;
	private final Clock clock;

	public AnalyticsQueryUseCase(AuditTrail trail, Clock clock) {
		this.trail = trail;
		this.clock = clock;
	}

	public record DailyReport(LocalDate from, LocalDate to, List<DailyMetrics> days, DailyMetrics totals) {
	}

	/** Every day of the range, oldest first; a day without events reads as zeros. */
	@Transactional(readOnly = true)
	public DailyReport daily(UUID tenantId, LocalDate from, LocalDate to) {
		if (to.isBefore(from)) {
			throw new InvalidRequestException(List.of("to"));
		}
		if (ChronoUnit.DAYS.between(from, to) + 1 > MAX_DAYS) {
			throw new InvalidRequestException(List.of("from", "to"));
		}
		Map<LocalDate, DailyMetrics> stored = trail.daily(tenantId, from, to).stream()
				.collect(Collectors.toMap(DailyMetrics::date, Function.identity()));
		List<DailyMetrics> days = new ArrayList<>();
		DailyMetrics totals = DailyMetrics.empty(null);
		for (LocalDate day = from; !day.isAfter(to); day = day.plusDays(1)) {
			DailyMetrics metrics = stored.getOrDefault(day, DailyMetrics.empty(day));
			days.add(metrics);
			totals = totals.plus(metrics);
		}
		return new DailyReport(from, to, days, totals);
	}

	@Transactional(readOnly = true)
	public Page<AuditEntry> entries(UUID tenantId, String eventType, Long cursor, int limit) {
		return trail.entries(tenantId, eventType, cursor, limit);
	}

	/** Recalculates the tenant's whole read model from its audit trail (Sprint 4, S4-11). */
	@Transactional
	public int rebuild(UUID tenantId) {
		return trail.rebuild(tenantId, clock.instant());
	}
}
