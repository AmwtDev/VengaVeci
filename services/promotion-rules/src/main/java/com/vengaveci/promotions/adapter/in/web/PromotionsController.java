package com.vengaveci.promotions.adapter.in.web;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import com.vengaveci.promotions.application.usecase.PromotionDecisionUseCase;
import com.vengaveci.promotions.application.usecase.PromotionQueryUseCase;
import com.vengaveci.promotions.domain.Promotion;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * The owner's review of rescue promotions (Flow B, RF-12, RF-15). The tenant always comes from the verified
 * token; a promotion of another tenant reads as not found.
 */
@RestController
@RequestMapping("/api/v1/promotions")
public class PromotionsController {

	private final PromotionQueryUseCase query;
	private final PromotionDecisionUseCase decisions;
	private final CallerTenantResolver callerTenant;

	public PromotionsController(
			PromotionQueryUseCase query,
			PromotionDecisionUseCase decisions,
			CallerTenantResolver callerTenant) {
		this.query = query;
		this.decisions = decisions;
		this.callerTenant = callerTenant;
	}

	@GetMapping
	@PreAuthorize("@promotionsAccess.permits(authentication, 'LIST_PROMOTIONS')")
	public PromotionListResponse promotions(
			@RequestParam(required = false) String status,
			@AuthenticationPrincipal Jwt jwt) {
		UUID tenantId = callerTenant.resolve(jwt);
		Instant now = query.now();
		return new PromotionListResponse(query.list(tenantId, RequestValues.optionalStatus(status)).stream()
				.map(promotion -> PromotionResponse.from(promotion, now))
				.toList());
	}

	@GetMapping("/{promotionId}")
	@PreAuthorize("@promotionsAccess.permits(authentication, 'READ_PROMOTION')")
	public PromotionResponse promotion(@PathVariable String promotionId, @AuthenticationPrincipal Jwt jwt) {
		UUID tenantId = callerTenant.resolve(jwt);
		return PromotionResponse.from(
				query.get(tenantId, RequestValues.uuid(promotionId, "promotionId")), query.now());
	}

	@PostMapping("/{promotionId}/approval")
	@PreAuthorize("@promotionsAccess.permits(authentication, 'APPROVE_PROMOTION')")
	public PromotionResponse approve(
			@PathVariable String promotionId,
			@Valid @RequestBody ApprovalRequest request,
			@AuthenticationPrincipal Jwt jwt,
			HttpServletRequest httpRequest) {
		UUID tenantId = callerTenant.resolve(jwt);
		Promotion approved = decisions.approve(
				tenantId,
				RequestValues.uuid(promotionId, "promotionId"),
				new PromotionDecisionUseCase.Approval(
						RequestValues.uuid(request.storeId(), "storeId"),
						request.priceCents(),
						request.title(),
						request.clearanceReason()),
				jwt.getSubject(),
				ApiErrorResponseWriter.correlationId(httpRequest));
		return PromotionResponse.from(approved, query.now());
	}

	@PostMapping("/{promotionId}/rejection")
	@PreAuthorize("@promotionsAccess.permits(authentication, 'REJECT_PROMOTION')")
	public PromotionResponse reject(
			@PathVariable String promotionId,
			@Valid @RequestBody RejectionRequest request,
			@AuthenticationPrincipal Jwt jwt) {
		UUID tenantId = callerTenant.resolve(jwt);
		Promotion rejected = decisions.reject(
				tenantId, RequestValues.uuid(promotionId, "promotionId"), request.reason(), jwt.getSubject());
		return PromotionResponse.from(rejected, query.now());
	}

	@PostMapping("/{promotionId}/publication")
	@PreAuthorize("@promotionsAccess.permits(authentication, 'PUBLISH_PROMOTION')")
	public PromotionResponse publish(
			@PathVariable String promotionId,
			@AuthenticationPrincipal Jwt jwt,
			HttpServletRequest httpRequest) {
		UUID tenantId = callerTenant.resolve(jwt);
		Promotion published = decisions.publish(
				tenantId,
				RequestValues.uuid(promotionId, "promotionId"),
				jwt.getSubject(),
				ApiErrorResponseWriter.correlationId(httpRequest));
		return PromotionResponse.from(published, query.now());
	}

	public record ApprovalRequest(
			@NotNull String storeId,
			@Min(1) @Max(100_000_000) Long priceCents,
			@Size(max = Promotion.MAX_TITLE_LENGTH) String title,
			@Size(max = Promotion.MAX_REASON_LENGTH) String clearanceReason) {
	}

	public record RejectionRequest(@NotBlank @Size(max = Promotion.MAX_REASON_LENGTH) String reason) {
	}

	public record PromotionResponse(
			String promotionId,
			String tenantId,
			String status,
			String lotId,
			String productId,
			LocalDate expiresOn,
			BigDecimal quantity,
			long unitCostCents,
			long costCents,
			long minimumMarginCents,
			long minimumPriceCents,
			long suggestedPriceCents,
			Instant validFrom,
			Instant validUntil,
			Instant proposedAt,
			String storeId,
			String title,
			Long priceCents,
			String clearanceReason,
			Instant approvedAt,
			String rejectionReason,
			Instant rejectedAt,
			Instant publishedAt) {

		static PromotionResponse from(Promotion promotion, Instant now) {
			return new PromotionResponse(
					promotion.id().toString(),
					promotion.tenantId().toString(),
					promotion.statusAt(now).name(),
					promotion.lotId().toString(),
					promotion.productId().toString(),
					promotion.expiresOn(),
					promotion.quantity(),
					promotion.unitCostCents(),
					promotion.costCents(),
					promotion.minimumMarginCents(),
					promotion.minimumPriceCents(),
					promotion.suggestedPriceCents(),
					promotion.validFrom(),
					promotion.validUntil(),
					promotion.proposedAt(),
					promotion.storeId() == null ? null : promotion.storeId().toString(),
					promotion.title(),
					promotion.priceCents(),
					promotion.clearanceReason(),
					promotion.approvedAt(),
					promotion.rejectionReason(),
					promotion.rejectedAt(),
					promotion.publishedAt());
		}
	}

	public record PromotionListResponse(List<PromotionResponse> items) {
	}
}
