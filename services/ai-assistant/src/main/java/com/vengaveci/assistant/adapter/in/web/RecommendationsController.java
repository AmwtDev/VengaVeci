package com.vengaveci.assistant.adapter.in.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.regex.Pattern;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.vengaveci.assistant.application.usecase.RecommendationQueryUseCase;
import com.vengaveci.assistant.domain.Page;
import com.vengaveci.assistant.domain.Proposal;
import com.vengaveci.assistant.domain.Recommendation;
import com.vengaveci.assistant.domain.RecommendationStatus;

/**
 * The owner's recommendations (API spec 3.4, {@code GET /recommendations}). Only OWNER, and always the tenant of the
 * verified token (AR-02, NFR-05). Approval is in Promotion Rules; here the owner reads or dismisses.
 */
@RestController
@RequestMapping("/api/v1/recommendations")
@PreAuthorize("hasRole('OWNER')")
class RecommendationsController {

	private static final Pattern CURSOR = Pattern.compile("^[0-9]{1,15}_[0-9a-f-]{36}$");

	private final RecommendationQueryUseCase recommendations;
	private final CallerTenantResolver callerTenant;

	RecommendationsController(RecommendationQueryUseCase recommendations, CallerTenantResolver callerTenant) {
		this.recommendations = recommendations;
		this.callerTenant = callerTenant;
	}

	@GetMapping
	RecommendationListResponse list(
			@AuthenticationPrincipal Jwt jwt,
			@RequestParam(required = false) String status,
			@RequestParam(required = false) String cursor,
			@RequestParam(required = false) Integer limit) {
		RecommendationStatus filter = status == null ? null : RequestValues.enumValue(RecommendationStatus.class,
				status, "status");
		if (cursor != null && !CURSOR.matcher(cursor).matches()) {
			throw RequestValues.invalid("cursor");
		}
		Page<Recommendation> page = recommendations.list(callerTenant.resolve(jwt), filter, cursor,
				RequestValues.limit(limit, 20, 100));
		Instant now = recommendations.now();
		return new RecommendationListResponse(
				page.items().stream().map(item -> RecommendationResponse.of(item, now)).toList(),
				page.nextCursor());
	}

	@GetMapping("/{recommendationId}")
	RecommendationResponse get(@AuthenticationPrincipal Jwt jwt, @PathVariable String recommendationId) {
		return RecommendationResponse.of(recommendations.get(callerTenant.resolve(jwt),
				RequestValues.uuid(recommendationId, "recommendationId")), recommendations.now());
	}

	@PostMapping("/{recommendationId}/dismissal")
	RecommendationResponse dismiss(@AuthenticationPrincipal Jwt jwt, @PathVariable String recommendationId) {
		return RecommendationResponse.of(recommendations.dismiss(callerTenant.resolve(jwt),
				RequestValues.uuid(recommendationId, "recommendationId"), jwt.getSubject()), recommendations.now());
	}

	record RecommendationListResponse(List<RecommendationResponse> items, String nextCursor) {
	}

	record RecommendationItemResponse(UUID productId, String quantity) {
	}

	record RecommendationResponse(
			UUID recommendationId,
			UUID lotId,
			UUID productId,
			RecommendationStatus status,
			Recommendation.Source source,
			String title,
			List<RecommendationItemResponse> items,
			long suggestedPriceCents,
			long minimumPriceCents,
			long costCents,
			int validHours,
			Instant validUntil,
			String message,
			String reason,
			BigDecimal confidence,
			String modelId,
			String modelVersion,
			String promptVersion,
			String promptHash,
			String fallbackReason,
			List<String> modelViolations,
			Instant createdAt,
			Instant decidedAt,
			UUID acceptedPromotionId,
			Long acceptedPriceCents) {

		static RecommendationResponse of(Recommendation r, Instant now) {
			Proposal p = r.proposal();
			return new RecommendationResponse(r.id(), r.lotId(), r.productId(), r.statusAt(now), r.source(),
					p.title(), p.items().stream()
							.map(item -> new RecommendationItemResponse(item.productId(),
									item.quantity().toPlainString()))
							.toList(),
					p.suggestedPriceCents(), r.minimumPriceCents(), r.costCents(), p.validHours(), r.validUntil(),
					p.message(), p.reason(), p.confidence(), r.modelId(), r.modelVersion(), r.promptVersion(),
					r.promptHash(), r.fallbackReason(), r.modelViolations(), r.createdAt(), r.decidedAt(),
					r.acceptedPromotionId(), r.acceptedPriceCents());
		}
	}
}
