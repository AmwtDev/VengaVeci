package com.vengaveci.analytics.adapter.in.web;

/** The response records of {@link AnalyticsController}, for the contract test against the OpenAPI file. */
public final class AnalyticsContractTypes {

	public static final Class<?> DAILY_REPORT = AnalyticsController.DailyReportResponse.class;
	public static final Class<?> DAILY_METRICS = AnalyticsController.DailyMetricsResponse.class;
	public static final Class<?> TOTALS = AnalyticsController.TotalsResponse.class;
	public static final Class<?> REBUILD = AnalyticsController.RebuildResponse.class;
	public static final Class<?> AUDIT_EVENT_LIST = AnalyticsController.AuditEventListResponse.class;
	public static final Class<?> AUDIT_EVENT = AnalyticsController.AuditEventResponse.class;

	private AnalyticsContractTypes() {
	}
}
