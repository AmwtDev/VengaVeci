package com.vengaveci.promotions.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

import com.vengaveci.promotions.domain.PromotionRuleException.Reason;

/**
 * A rescue basket for one lot at risk of spoiling (RF-12): the product, the quantity at risk, the prices that
 * BR-02 allows, and the validity, which ends when the lot expires. The owner approves it with a store and a
 * price, or rejects it; only an approved promotion can be published (BR-03). Each change raises the version,
 * which the repository uses to refuse a concurrent change.
 */
public record Promotion(
		UUID id,
		UUID tenantId,
		UUID sourceEventId,
		UUID lotId,
		UUID productId,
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
		PromotionStatus status,
		UUID storeId,
		String title,
		Long priceCents,
		String clearanceReason,
		String approvedBy,
		Instant approvedAt,
		String rejectionReason,
		String rejectedBy,
		Instant rejectedAt,
		String publishedBy,
		Instant publishedAt,
		long version) {

	public static final int MAX_TITLE_LENGTH = 80;
	public static final int MAX_REASON_LENGTH = 200;
	public static final String DEFAULT_TITLE = "Canasta de rescate";

	public static Promotion propose(UUID id, UUID tenantId, UUID sourceEventId, UUID lotId, UUID productId,
			LocalDate expiresOn, BigDecimal quantity, long unitCostCents, RescuePricing.Prices prices,
			Instant proposedAt, Instant validUntil) {
		return new Promotion(id, tenantId, sourceEventId, lotId, productId, expiresOn, quantity, unitCostCents,
				prices.costCents(), prices.minimumMarginCents(), prices.minimumPriceCents(),
				prices.suggestedPriceCents(), proposedAt, validUntil, proposedAt, PromotionStatus.PROPOSED,
				null, DEFAULT_TITLE, null, null, null, null, null, null, null, null, null, 1);
	}

	/** The status a reader sees at {@code now}: an open promotion whose validity has ended reads as EXPIRED. */
	public PromotionStatus statusAt(Instant now) {
		boolean open = status == PromotionStatus.PROPOSED || status == PromotionStatus.APPROVED;
		return open && !now.isBefore(validUntil) ? PromotionStatus.EXPIRED : status;
	}

	/**
	 * BR-02: the price must reach cost plus the minimum margin, unless a clearance reason documents why it may
	 * not. Without a price, the suggested price is used.
	 */
	public Promotion approve(UUID storeId, Long requestedPriceCents, String requestedTitle, String clearance,
			String by, Instant at) {
		requireOpen(PromotionStatus.PROPOSED, at, "Only a proposed promotion can be approved.");
		long price = requestedPriceCents == null ? suggestedPriceCents : requestedPriceCents;
		if (price <= 0) {
			throw new IllegalArgumentException("The price must be positive.");
		}
		String reason = blankToNull(clearance);
		if (price < minimumPriceCents && reason == null) {
			throw new PromotionRuleException(Reason.BELOW_MINIMUM_PRICE,
					"The price is below cost plus the minimum margin; a clearance reason is required.");
		}
		String newTitle = blankToNull(requestedTitle) == null ? title : requestedTitle.strip();
		return new Promotion(id, tenantId, sourceEventId, lotId, productId, expiresOn, quantity, unitCostCents,
				costCents, minimumMarginCents, minimumPriceCents, suggestedPriceCents, validFrom, validUntil,
				proposedAt, PromotionStatus.APPROVED, storeId, newTitle, price,
				price < minimumPriceCents ? reason : null, by, at, null, null, null, null, null, version + 1);
	}

	public Promotion reject(String reason, String by, Instant at) {
		requireOpen(PromotionStatus.PROPOSED, at, "Only a proposed promotion can be rejected.");
		return new Promotion(id, tenantId, sourceEventId, lotId, productId, expiresOn, quantity, unitCostCents,
				costCents, minimumMarginCents, minimumPriceCents, suggestedPriceCents, validFrom, validUntil,
				proposedAt, PromotionStatus.REJECTED, storeId, title, priceCents, clearanceReason, approvedBy,
				approvedAt, reason.strip(), by, at, null, null, version + 1);
	}

	/** BR-01: an approved promotion has its store, price, products, and dates; publishing it needs no input. */
	public Promotion publish(String by, Instant at) {
		requireOpen(PromotionStatus.APPROVED, at, "Only an approved promotion can be published.");
		return new Promotion(id, tenantId, sourceEventId, lotId, productId, expiresOn, quantity, unitCostCents,
				costCents, minimumMarginCents, minimumPriceCents, suggestedPriceCents, validFrom, validUntil,
				proposedAt, PromotionStatus.PUBLISHED, storeId, title, priceCents, clearanceReason, approvedBy,
				approvedAt, null, null, null, by, at, version + 1);
	}

	private void requireOpen(PromotionStatus expected, Instant at, String message) {
		PromotionStatus current = statusAt(at);
		if (current == PromotionStatus.EXPIRED) {
			throw new PromotionRuleException(Reason.EXPIRED, "The promotion's validity has ended.");
		}
		if (current != expected) {
			throw new PromotionRuleException(Reason.INVALID_STATE, message);
		}
	}

	private static String blankToNull(String value) {
		return value == null || value.isBlank() ? null : value.strip();
	}
}
