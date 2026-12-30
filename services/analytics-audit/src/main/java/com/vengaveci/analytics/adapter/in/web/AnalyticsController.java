package com.vengaveci.analytics.adapter.in.web;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.vengaveci.analytics.application.usecase.AnalyticsQueryUseCase;
import com.vengaveci.analytics.application.usecase.AnalyticsQueryUseCase.DailyReport;
import com.vengaveci.analytics.domain.AuditEntry;
import com.vengaveci.analytics.domain.DailyMetrics;
import com.vengaveci.analytics.domain.Page;

/**
 * The owner's indicators and audit trail (Sprint 4, S4-05 and S4-04). Only OWNER, and always the tenant of the
 * verified token (AR-02, NFR-05); a tenant id sent in the request is ignored.
 */
@RestController
@RequestMapping("/api/v1")
@PreAuthorize("hasRole('OWNER')")
class AnalyticsController {

	private static final Pattern EVENT_TYPE = Pattern.compile("^[A-Z][A-Za-z]{1,50}\\.v[1-9][0-9]?$");

	private final AnalyticsQueryUseCase analytics;
	private final CallerTenantResolver callerTenant;

	AnalyticsController(AnalyticsQueryUseCase analytics, CallerTenantResolver callerTenant) {
		this.analytics = analytics;
		this.callerTenant = callerTenant;
	}

	@GetMapping("/analytics/daily")
	DailyReportResponse daily(
			@AuthenticationPrincipal Jwt jwt,
			@RequestParam(required = false) String from,
			@RequestParam(required = false) String to) {
		LocalDate first = required(RequestValues.date(from, "from"), "from");
		LocalDate last = required(RequestValues.date(to, "to"), "to");
		return DailyReportResponse.of(analytics.daily(callerTenant.resolve(jwt), first, last));
	}

	@PostMapping("/analytics/rebuild")
	RebuildResponse rebuild(@AuthenticationPrincipal Jwt jwt) {
		return new RebuildResponse(analytics.rebuild(callerTenant.resolve(jwt)));
	}

	@GetMapping("/audit/events")
	AuditEventListResponse audit(
			@AuthenticationPrincipal Jwt jwt,
			@RequestParam(required = false) String eventType,
			@RequestParam(required = false) String cursor,
			@RequestParam(required = false) Integer limit) {
		if (eventType != null && !EVENT_TYPE.matcher(eventType).matches()) {
			throw RequestValues.invalid("eventType");
		}
		Page<AuditEntry> page = analytics.entries(callerTenant.resolve(jwt), eventType,
				RequestValues.cursor(cursor), RequestValues.limit(limit, 50, 200));
		return new AuditEventListResponse(
				page.items().stream().map(AuditEventResponse::of).toList(),
				page.nextCursor() == null ? null : page.nextCursor().toString());
	}

	private static LocalDate required(LocalDate value, String field) {
		if (value == null) {
			throw RequestValues.invalid(field);
		}
		return value;
	}

	record DailyReportResponse(LocalDate from, LocalDate to, List<DailyMetricsResponse> days, TotalsResponse totals) {

		static DailyReportResponse of(DailyReport report) {
			return new DailyReportResponse(report.from(), report.to(),
					report.days().stream().map(DailyMetricsResponse::of).toList(),
					TotalsResponse.of(report.totals()));
		}
	}

	record DailyMetricsResponse(
			LocalDate date,
			long salesCount,
			long salesTotalCents,
			long wasteRecords,
			long wasteLines,
			long ordersCreated,
			long ordersPickedUp,
			long ordersPickedUpTotalCents,
			long ordersCancelled,
			long promotionsPublished) {

		static DailyMetricsResponse of(DailyMetrics metrics) {
			return new DailyMetricsResponse(metrics.date(), metrics.salesCount(), metrics.salesTotalCents(),
					metrics.wasteRecords(), metrics.wasteLines(), metrics.ordersCreated(), metrics.ordersPickedUp(),
					metrics.ordersPickedUpTotalCents(), metrics.ordersCancelled(), metrics.promotionsPublished());
		}
	}

	record TotalsResponse(
			long salesCount,
			long salesTotalCents,
			long wasteRecords,
			long wasteLines,
			long ordersCreated,
			long ordersPickedUp,
			long ordersPickedUpTotalCents,
			long ordersCancelled,
			long promotionsPublished) {

		static TotalsResponse of(DailyMetrics metrics) {
			return new TotalsResponse(metrics.salesCount(), metrics.salesTotalCents(), metrics.wasteRecords(),
					metrics.wasteLines(), metrics.ordersCreated(), metrics.ordersPickedUp(),
					metrics.ordersPickedUpTotalCents(), metrics.ordersCancelled(), metrics.promotionsPublished());
		}
	}

	record RebuildResponse(int days) {
	}

	record AuditEventListResponse(List<AuditEventResponse> items, String nextCursor) {
	}

	record AuditEventResponse(
			UUID eventId,
			String eventType,
			String aggregateType,
			String aggregateId,
			String producer,
			String correlationId,
			Instant occurredAt,
			Instant receivedAt) {

		static AuditEventResponse of(AuditEntry entry) {
			return new AuditEventResponse(entry.eventId(), entry.eventType(), entry.aggregateType(),
					entry.aggregateId(), entry.producer(), entry.correlationId(), entry.occurredAt(),
					entry.receivedAt());
		}
	}
}
